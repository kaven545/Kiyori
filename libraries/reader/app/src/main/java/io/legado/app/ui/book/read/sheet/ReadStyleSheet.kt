package io.legado.app.ui.book.read.sheet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.data.repository.ReadPreferences
import io.legado.app.ui.book.read.ConfigUpdate
import io.legado.app.ui.book.read.ReadBookButtonConfigItem
import io.legado.app.ui.book.read.ReadBookIntent
import io.legado.app.ui.book.read.ReadBookSheet
import io.legado.app.ui.book.read.ReadBookStyleConfig
import io.legado.app.ui.book.read.ReadSheetConfigUiState
import io.legado.app.ui.widget.components.tabRow.CardTabRow

/**
 * 阅读控制中心抽屉（底栏最右设置按钮）：
 * 「全局 · 菜单 · 信息 · 更多」4 个主选项卡同级无缝切换，顶部固定缩窄高度，
 * 避免点按不同选项卡时出现页内切换/跳子路由/弹叠层的割裂体验。
 */
@Composable
fun ReadStyleContent(
    onOpenTypographyConfig: () -> Unit,
    onOpenInformationConfig: () -> Unit,
    onOpenPaddingConfig: () -> Unit,
    onOpenMoreConfig: () -> Unit,
    onOpenBgTextConfig: (Int) -> Unit,
    onOpenFontSelect: () -> Unit,
    onToggleDayNight: () -> Unit,
    onPageChanged: (Int) -> Unit = {},
    readMenuCustomIcons: Map<String, String> = emptyMap(),
    bottomBarButtons: List<ReadBookButtonConfigItem> = emptyList(),
    preferences: ReadPreferences,
    eyeProtectionEnabled: Boolean,
    modifier: Modifier = Modifier,
    onIntent: (ReadBookIntent) -> Unit,
    styleConfig: ReadBookStyleConfig = ReadBookStyleConfig(),
    sheetConfig: ReadSheetConfigUiState? = null,
    onOpenTextSelectMenuConfig: () -> Unit = {
        onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.TextSelectMenuConfig))
    },
    onPickBookmarkBadgeImage: () -> Unit = {},
    onResetBookmarkBadge: () -> Unit = {
        onIntent(ReadBookIntent.ClearBookmarkBadgeImage)
    },
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabTitles = listOf(
        stringResource(R.string.read_config_global_theme),
        stringResource(R.string.read_config_menu_system),
        stringResource(R.string.information),
        stringResource(R.string.more_setting),
    )

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        CardTabRow(
            tabTitles = tabTitles,
            selectedTabIndex = selectedTab,
            onTabSelected = { index ->
                if (index == 2 && sheetConfig == null) {
                    onOpenInformationConfig()
                } else if (index == 3 && sheetConfig == null) {
                    onOpenMoreConfig()
                } else {
                    selectedTab = index
                    onPageChanged(index)
                }
            },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
        )

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            label = "ReadStyleTabContent",
        ) { tab ->
            when (tab) {
                0 -> GlobalThemePage(
                    onToggleDayNight = onToggleDayNight,
                    eyeProtectionEnabled = eyeProtectionEnabled,
                    onOpenBgTextConfig = onOpenBgTextConfig,
                    onOpenTypographyConfig = onOpenTypographyConfig,
                    onOpenPaddingConfig = onOpenPaddingConfig,
                    onOpenFontSelect = onOpenFontSelect,
                    onShareLayoutChange = { shareLayout ->
                        onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.ShareLayout(shareLayout)))
                    },
                    onStyleSelect = { index ->
                        onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.StyleSelect(index)))
                    },
                    modifier = Modifier.padding(horizontal = 16.dp),
                    onIntent = onIntent,
                    styleConfig = styleConfig,
                    sheetConfig = sheetConfig,
                    preferences = preferences,
                )

                1 -> SystemMenuPage(
                    preferences = preferences,
                    styleConfig = styleConfig,
                    customIcons = readMenuCustomIcons,
                    bottomBarButtons = bottomBarButtons,
                    onIntent = onIntent,
                )

                2 -> if (sheetConfig != null) {
                    TypographyPage(
                        config = sheetConfig,
                        onIntent = onIntent,
                        onOpenFontSelect = onOpenFontSelect,
                        onOpenTitleFontSelect = {},
                        onOpenShadowSet = {},
                        onOpenUnderlineConfig = {},
                        onOpenHighlightRule = {},
                        section = TypographySection.Information,
                        onOpenPaddingConfig = onOpenPaddingConfig,
                    )
                }

                3 -> MoreConfigContent(
                    preferences = preferences,
                    onIntent = onIntent,
                    onOpenClickRegionalConfig = {
                        onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.ClickActionConfig))
                    },
                    onOpenPageKeyConfig = {
                        onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.PageKeyConfig))
                    },
                    onOpenTextSelectMenuConfig = onOpenTextSelectMenuConfig,
                    onPickBookmarkBadgeImage = onPickBookmarkBadgeImage,
                    onResetBookmarkBadge = onResetBookmarkBadge,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }
}
