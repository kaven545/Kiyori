package com.kiyori.feature.settings.screens.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
    CHAT(R.string.theme_tab_chat, Icons.Default.ChatBubble, KiyoriSemanticTone.PURPLE),
    BACKGROUND(R.string.theme_tab_background, Icons.Default.Wallpaper, KiyoriSemanticTone.PINK),
    INPUT(R.string.theme_tab_input, Icons.Default.Keyboard, KiyoriSemanticTone.CYAN),
    INTERFACE(R.string.theme_tab_interface, Icons.Outlined.Tune, KiyoriSemanticTone.ORANGE),
}

@Composable
internal fun ThemeSettingsTabbedContent(
    selectedTab: ThemeSettingsTab,
    onSelectedTabChange: (ThemeSettingsTab) -> Unit,
    basicContent: @Composable () -> Unit,
    backgroundContent: @Composable () -> Unit,
    chatTabContent: @Composable (footer: @Composable () -> Unit) -> Unit,
    inputContent: @Composable () -> Unit,
    interfaceContent: @Composable () -> Unit,
    footerContent: @Composable () -> Unit,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    val tabListState = rememberLazyListState()

    LaunchedEffect(selectedTab) {
        scrollState.scrollTo(0)
        tabListState.animateScrollToItem(selectedTab.ordinal)
    }

    Column(modifier = modifier) {
        LazyRow(
            state = tabListState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ThemeSettingsTab.entries, key = { it.name }) { tab ->
                ThemeSettingsTabPill(
                    tab = tab,
                    selected = selectedTab == tab,
                    onClick = { onSelectedTabChange(tab) },
                )
            }
        }

        if (selectedTab == ThemeSettingsTab.CHAT) {
            // 聊天标签使用顶部固定实时预览 + 下方滚动参数区，避免反复上下滚动。
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                chatTabContent(footerContent)
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(scrollState)
                        .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (selectedTab) {
                    ThemeSettingsTab.BASIC -> basicContent()
                    ThemeSettingsTab.BACKGROUND -> backgroundContent()
                    ThemeSettingsTab.INPUT -> inputContent()
                    ThemeSettingsTab.INTERFACE -> interfaceContent()
                    ThemeSettingsTab.CHAT -> Unit
                }
                footerContent()
            }
        }
    }
}

@Composable
private fun ThemeSettingsTabPill(
    tab: ThemeSettingsTab,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val iconColors = tab.iconTone.resolveColors()
    Surface(
        modifier =
            Modifier
                .heightIn(min = 42.dp)
                .clip(KiyoriUiShapes.control)
                .semantics { this.selected = selected }
                .clickable(role = Role.Tab, onClick = onClick),
        shape = KiyoriUiShapes.control,
        color = if (selected) colors.accent else colors.cardBackground,
        border = if (selected) null else BorderStroke(0.8.dp, colors.divider),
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
    val colors = LocalKiyoriSettingsColors.current
    Spacer(modifier = Modifier.height(4.dp))
    OutlinedButton(
        onClick = onReset,
        shape = KiyoriUiShapes.control,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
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
