package io.legado.app.ui.config.themeConfig

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.settingItem.*

/**
 * 阅读界面与交互设置。
 * 全局主题、深浅模式、字体、字号缩放与状态栏显示统一由 Kiyori「设置 - 界面定制」接管，
 * 此处仅保留阅读专属的导航、分栏与书籍详情外观，不再提供冲突的局部主题设置。
 */
@Composable
fun ThemeConfigScreen(
    state: ThemeConfigUiState,
    onIntent: (ThemeConfigIntent) -> Unit,
    onBackClick: () -> Unit,
) {
    val appShell = state.appShell
    val theme = state.theme
    ReaderSettingsPage(title = "界面与交互", onBack = onBackClick) {
        SplicedColumnGroup(title = "布局与转场") {
            ClickableSettingItem(
                title = stringResource(R.string.main_navigation_settings),
                description = stringResource(R.string.main_navigation_settings_summary),
                onClick = { onIntent(ThemeConfigIntent.ShowSheet(ThemeConfigSheet.MainNavigation)) },
            )
            DropdownListSettingItem(
                title = stringResource(R.string.tabletInterface),
                selectedValue = appShell.tabletInterface,
                displayEntries = stringArrayResource(R.array.tabletInterface),
                entryValues = stringArrayResource(R.array.tabletInterface_value),
                onValueChange = { onIntent(ThemeConfigIntent.SetTabletInterface(it)) },
            )
            DropdownListSettingItem(
                title = stringResource(R.string.multi_pane_layout),
                selectedValue = appShell.multiPaneMode,
                displayEntries = stringArrayResource(R.array.multi_pane_layout_entries),
                entryValues = stringArrayResource(R.array.multi_pane_layout_values),
                onValueChange = { onIntent(ThemeConfigIntent.SetMultiPaneMode(it)) },
            )
            SwitchSettingItem(
                title = stringResource(R.string.reader_shared_element),
                description = stringResource(R.string.reader_shared_element_summary),
                checked = appShell.readerSharedElementEnabled,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetReaderSharedElementEnabled(it)) },
            )
            SwitchSettingItem(
                title = stringResource(R.string.show_swipe_animation),
                description = "切换书架分组与主标签页时启用平滑滑动过渡",
                checked = appShell.swipeAnimation,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetSwipeAnimation(it)) },
            )
        }
        SplicedColumnGroup(title = stringResource(R.string.book_info_page)) {
            SwitchSettingItem(
                title = stringResource(R.string.book_info_follow_cover_color),
                description = stringResource(R.string.book_info_follow_cover_color_summary),
                checked = theme.bookInfoFollowCoverColor,
                onCheckedChange = { value ->
                    onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoFollowCoverColor = value) })
                },
            )
            DropdownListSettingItem(
                title = stringResource(R.string.book_info_network_cover_background),
                selectedValue = theme.bookInfoNetworkCoverBackground,
                displayEntries = stringArrayResource(R.array.book_info_background_blur_entries),
                entryValues = stringArrayResource(R.array.book_info_background_blur_values),
                onValueChange = { value ->
                    onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoNetworkCoverBackground = value) })
                },
            )
            DropdownListSettingItem(
                title = stringResource(R.string.book_info_default_cover_background),
                selectedValue = theme.bookInfoDefaultCoverBackground,
                displayEntries = stringArrayResource(R.array.book_info_background_blur_entries),
                entryValues = stringArrayResource(R.array.book_info_background_blur_values),
                onValueChange = { value ->
                    onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoDefaultCoverBackground = value) })
                },
            )
            SwitchSettingItem(
                title = stringResource(R.string.book_info_author_search_fallback),
                description = stringResource(R.string.book_info_author_search_fallback_summary),
                checked = theme.bookInfoAuthorSearchFallback,
                onCheckedChange = { value ->
                    onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoAuthorSearchFallback = value) })
                },
            )
        }
    }
    MainNavigationSettingsSheet(
        show = state.activeSheet == ThemeConfigSheet.MainNavigation,
        settings = appShell,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissSheet) },
        onSetVisible = { route, visible -> onIntent(ThemeConfigIntent.SetMainDestinationVisible(route, visible)) },
        onSetOrder = { onIntent(ThemeConfigIntent.SetMainNavigationOrder(it)) },
        onSetDefault = { onIntent(ThemeConfigIntent.SetDefaultHomePage(it)) },
        onRequestNavigationIcon = { onIntent(ThemeConfigIntent.RequestNavigationIcon(it)) },
        onClearNavigationIcon = { onIntent(ThemeConfigIntent.SelectNavigationIcon(it, "")) },
        onSetLabelVisibilityMode = { onIntent(ThemeConfigIntent.SetLabelVisibilityMode(it)) },
    )
}
