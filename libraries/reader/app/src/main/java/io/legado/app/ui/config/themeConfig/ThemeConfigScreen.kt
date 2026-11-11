package io.legado.app.ui.config.themeConfig

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.FontFolderState
import io.legado.app.ui.widget.components.FontSelectSheet
import io.legado.app.ui.widget.components.dialog.TimePickerDialog
import io.legado.app.ui.widget.components.settingItem.*

/** Kiyori 界面设置仅暴露实际生效的选项；正文样式继续在阅读设置中维护。 */
@Composable
fun ThemeConfigScreen(
    state: ThemeConfigUiState,
    onIntent: (ThemeConfigIntent) -> Unit,
    onBackClick: () -> Unit,
) {
    val appShell = state.appShell
    val theme = state.theme
    ReaderSettingsPage(title = "界面与交互", onBack = onBackClick) {
        SplicedColumnGroup(title = "显示与文字") {
            DropdownListSettingItem(title = stringResource(R.string.theme_mode),
                selectedValue = appShell.themeMode, displayEntries = stringArrayResource(R.array.theme_mode),
                entryValues = stringArrayResource(R.array.theme_mode_v),
                onValueChange = { onIntent(ThemeConfigIntent.SetThemeMode(it)) })
            ClickableSettingItem(title = stringResource(R.string.font_setting),
                onClick = { onIntent(ThemeConfigIntent.ShowSheet(ThemeConfigSheet.Font)) })
            SliderSettingItem(title = stringResource(R.string.font_scale),
                value = appShell.fontScale.toFloat(), defaultValue = 10f, valueRange = 8f..16f, steps = 7,
                valueLabel = { "${(it * 10).toInt()}%" },
                onValueChange = { onIntent(ThemeConfigIntent.SetFontScale(it.toInt())) })
            SwitchSettingItem(title = stringResource(R.string.show_status), checked = appShell.showStatusBar,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetShowStatusBar(it)) })
        }
        SplicedColumnGroup(title = "导航与窗口") {
            ClickableSettingItem(title = stringResource(R.string.main_navigation_settings),
                description = stringResource(R.string.main_navigation_settings_summary),
                onClick = { onIntent(ThemeConfigIntent.ShowSheet(ThemeConfigSheet.MainNavigation)) })
            DropdownListSettingItem(title = stringResource(R.string.tabletInterface),
                selectedValue = appShell.tabletInterface, displayEntries = stringArrayResource(R.array.tabletInterface),
                entryValues = stringArrayResource(R.array.tabletInterface_value),
                onValueChange = { onIntent(ThemeConfigIntent.SetTabletInterface(it)) })
            DropdownListSettingItem(title = stringResource(R.string.multi_pane_layout),
                selectedValue = appShell.multiPaneMode, displayEntries = stringArrayResource(R.array.multi_pane_layout_entries),
                entryValues = stringArrayResource(R.array.multi_pane_layout_values),
                onValueChange = { onIntent(ThemeConfigIntent.SetMultiPaneMode(it)) })
            SwitchSettingItem(title = stringResource(R.string.predictive_back),
                description = stringResource(R.string.predictive_back_summary), checked = appShell.predictiveBackEnabled,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetPredictiveBackEnabled(it)) })
            SwitchSettingItem(title = stringResource(R.string.reader_shared_element),
                description = stringResource(R.string.reader_shared_element_summary), checked = appShell.readerSharedElementEnabled,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetReaderSharedElementEnabled(it)) })
            SwitchSettingItem(title = stringResource(R.string.show_swipe_animation), checked = appShell.swipeAnimation,
                onCheckedChange = { onIntent(ThemeConfigIntent.SetSwipeAnimation(it)) })
        }
        SplicedColumnGroup(title = stringResource(R.string.book_info_page)) {
            SwitchSettingItem(title = stringResource(R.string.book_info_follow_cover_color),
                description = stringResource(R.string.book_info_follow_cover_color_summary), checked = theme.bookInfoFollowCoverColor,
                onCheckedChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoFollowCoverColor = value) }) })
            DropdownListSettingItem(title = stringResource(R.string.book_info_network_cover_background),
                selectedValue = theme.bookInfoNetworkCoverBackground,
                displayEntries = stringArrayResource(R.array.book_info_background_blur_entries),
                entryValues = stringArrayResource(R.array.book_info_background_blur_values),
                onValueChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoNetworkCoverBackground = value) }) })
            DropdownListSettingItem(title = stringResource(R.string.book_info_default_cover_background),
                selectedValue = theme.bookInfoDefaultCoverBackground,
                displayEntries = stringArrayResource(R.array.book_info_background_blur_entries),
                entryValues = stringArrayResource(R.array.book_info_background_blur_values),
                onValueChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoDefaultCoverBackground = value) }) })
            SwitchSettingItem(title = stringResource(R.string.book_info_author_search_fallback),
                description = stringResource(R.string.book_info_author_search_fallback_summary), checked = theme.bookInfoAuthorSearchFallback,
                onCheckedChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(bookInfoAuthorSearchFallback = value) }) })
        }
        SplicedColumnGroup(title = stringResource(R.string.eye_protection)) {
            SwitchSettingItem(title = stringResource(R.string.eye_protection_enabled), checked = theme.eyeProtectionEnabled,
                onCheckedChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(eyeProtectionEnabled = value) }) })
            SwitchSettingItem(title = stringResource(R.string.eye_protection_auto_night), checked = theme.eyeProtectionAutoNight,
                onCheckedChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(eyeProtectionAutoNight = value) }) })
            if (theme.eyeProtectionEnabled || theme.eyeProtectionAutoNight) {
                SliderSettingItem(title = stringResource(R.string.color_temperature), value = theme.colorTemperature.toFloat(),
                    defaultValue = 50f, valueRange = 0f..100f,
                    onValueChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(colorTemperature = value.toInt()) }) })
                SwitchSettingItem(title = stringResource(R.string.eye_protection_schedule), checked = theme.eyeProtectionSchedule,
                    onCheckedChange = { value -> onIntent(ThemeConfigIntent.UpdateTheme { it.copy(eyeProtectionSchedule = value) }) })
                if (theme.eyeProtectionSchedule) {
                    ClickableSettingItem(title = stringResource(R.string.eye_protection_start_time), option = theme.eyeProtectionStartTime,
                        onClick = { onIntent(ThemeConfigIntent.RequestTimePicker(ThemeTimeField.EyeProtectionStart, theme.eyeProtectionStartTime)) })
                    ClickableSettingItem(title = stringResource(R.string.eye_protection_end_time), option = theme.eyeProtectionEndTime,
                        onClick = { onIntent(ThemeConfigIntent.RequestTimePicker(ThemeTimeField.EyeProtectionEnd, theme.eyeProtectionEndTime)) })
                }
            }
        }
    }
    MainNavigationSettingsSheet(show = state.activeSheet == ThemeConfigSheet.MainNavigation, settings = appShell,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissSheet) },
        onSetVisible = { route, visible -> onIntent(ThemeConfigIntent.SetMainDestinationVisible(route, visible)) },
        onSetOrder = { onIntent(ThemeConfigIntent.SetMainNavigationOrder(it)) },
        onSetDefault = { onIntent(ThemeConfigIntent.SetDefaultHomePage(it)) },
        onRequestNavigationIcon = { onIntent(ThemeConfigIntent.RequestNavigationIcon(it)) },
        onClearNavigationIcon = { onIntent(ThemeConfigIntent.SelectNavigationIcon(it, "")) },
        onSetLabelVisibilityMode = { onIntent(ThemeConfigIntent.SetLabelVisibilityMode(it)) })
    val folderState = remember(state.fontFolder) {
        FontFolderState.Loaded(state.fontFolder.takeIf(String::isNotEmpty)?.let(android.net.Uri::parse))
    }
    FontSelectSheet(show = state.activeSheet == ThemeConfigSheet.Font, title = stringResource(R.string.font_setting),
        folderState = folderState, selectedFontPath = theme.appFontPath,
        onDismissRequest = { onIntent(ThemeConfigIntent.DismissSheet) },
        onSelectFont = { onIntent(ThemeConfigIntent.SelectAppFont(it)) },
        onOpenFolderPicker = { onIntent(ThemeConfigIntent.RequestFontFolder) },
        startAction = { TextButton(onClick = { onIntent(ThemeConfigIntent.ClearAppFont); onIntent(ThemeConfigIntent.DismissSheet) }) {
            Text(stringResource(R.string.legado_md3_clear))
        } }, emptyText = stringResource(R.string.theme_config_no_font_files))
    (state.activeDialog as? ThemeConfigDialog.TimePicker)?.let { dialog ->
        TimePickerDialog(title = stringResource(if (dialog.field == ThemeTimeField.EyeProtectionStart)
            R.string.eye_protection_start_time else R.string.eye_protection_end_time), currentValue = dialog.currentValue,
            onDismissRequest = { onIntent(ThemeConfigIntent.DismissDialog) }, onConfirm = { value ->
                onIntent(ThemeConfigIntent.SetTime(dialog.field, value)); onIntent(ThemeConfigIntent.DismissDialog)
            })
    }
}
