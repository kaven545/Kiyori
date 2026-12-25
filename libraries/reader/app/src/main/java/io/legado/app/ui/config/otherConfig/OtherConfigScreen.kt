package io.legado.app.ui.config.otherConfig

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.ReaderHost
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnDivider
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.widget.components.settingItem.InputSettingItem
import io.legado.app.ui.widget.components.settingItem.SettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem

@Composable
fun OtherConfigScreen(
    state: OtherConfigUiState,
    onIntent: (OtherConfigIntent) -> Unit,
    onBackClick: () -> Unit,
    onNavigateToLab: () -> Unit = {},
) {
    val context = LocalContext.current
    val embeddedKiyori = LocalReaderDesign.current != null
    ReaderSettingsPage(
        title = "常规与高级",
        onBack = onBackClick,
    ) {
        SplicedColumnGroup(title = "语言与启动") {
            if (embeddedKiyori) {
                // 嵌入 Kiyori 时界面语言由宿主全局外观中心跨进程统一下发，避免本地语言选择器冲突。
                SplicedColumnDivider()
                SettingItem(
                    title = "界面语言",
                    description = "界面语言由 Kiyori「设置 › 界面定制 › 语言」统一管理",
                )
            } else {
                DropdownListSettingItem(
                    title = stringResource(R.string.language),
                    selectedValue = state.language,
                    displayEntries = stringArrayResource(R.array.language),
                    entryValues = stringArrayResource(R.array.language_value),
                    onValueChange = { onIntent(OtherConfigIntent.LanguageChanged(it)) }
                )
            }
            SwitchSettingItem(
                title = stringResource(R.string.pt_auto_refresh),
                description = stringResource(R.string.ps_auto_refresh),
                checked = state.autoRefresh,
                onCheckedChange = { onIntent(OtherConfigIntent.AutoRefreshChanged(it)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.pt_default_read),
                description = stringResource(R.string.ps_default_read),
                checked = state.defaultToRead,
                onCheckedChange = { onIntent(OtherConfigIntent.DefaultToReadChanged(it)) }
            )
        }

        SplicedColumnGroup(title = "书架与音频行为") {
            ClickableSettingItem(
                title = stringResource(R.string.book_tree_uri_t),
                description = state.defaultBookTreeUri?.takeIf { it.isNotBlank() } ?: "未指定，点击选择本地书籍目录",
                onClick = { onIntent(OtherConfigIntent.ShowOverlay(OtherConfigOverlay.FilePicker)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.anti_alias),
                description = stringResource(R.string.pref_anti_alias_summary),
                checked = state.antiAlias,
                onCheckedChange = { onIntent(OtherConfigIntent.AntiAliasChanged(it)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.replace_enable_default_t),
                description = stringResource(R.string.replace_enable_default_s),
                checked = state.replaceEnableDefault,
                onCheckedChange = { onIntent(OtherConfigIntent.ReplaceEnableDefaultChanged(it)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.show_add_to_shelf_alert_title),
                description = stringResource(R.string.show_add_to_shelf_alert_summary),
                checked = state.showAddToShelfAlert,
                onCheckedChange = { onIntent(OtherConfigIntent.ShowAddToShelfAlertChanged(it)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.media_button_on_exit_title),
                description = stringResource(R.string.media_button_on_exit_summary),
                checked = state.mediaButtonOnExit,
                onCheckedChange = { onIntent(OtherConfigIntent.MediaButtonOnExitChanged(it)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.read_aloud_by_media_button_title),
                description = stringResource(R.string.read_aloud_by_media_button_summary),
                checked = state.readAloudByMediaButton,
                onCheckedChange = { onIntent(OtherConfigIntent.ReadAloudByMediaButtonChanged(it)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.ignore_audio_focus_title),
                description = stringResource(R.string.ignore_audio_focus_summary),
                checked = state.ignoreAudioFocus,
                onCheckedChange = { onIntent(OtherConfigIntent.IgnoreAudioFocusChanged(it)) }
            )
        }

        SplicedColumnGroup(title = "局域网 Web 服务与上传") {
            SwitchSettingItem(
                title = stringResource(R.string.web_service_auto_start),
                description = "打开阅读时自动开启局域网书架与书源管理服务",
                checked = state.webServiceAutoStart,
                onCheckedChange = { onIntent(OtherConfigIntent.WebServiceAutoStartChanged(it)) }
            )
            InputSettingItem(
                title = stringResource(R.string.web_port_title),
                value = state.webPort.toString(),
                onConfirm = { value ->
                    value.toIntOrNull()?.takeIf { it in 1024..65535 }?.let {
                        onIntent(OtherConfigIntent.WebPortChanged(it))
                    }
                }
            )
            SwitchSettingItem(
                title = stringResource(R.string.web_service_wake_lock),
                description = stringResource(R.string.web_service_wake_lock_summary),
                checked = state.webServiceWakeLock,
                onCheckedChange = { onIntent(OtherConfigIntent.WebServiceWakeLockChanged(it)) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.direct_link_upload_rule),
                description = stringResource(R.string.direct_link_upload_rule_summary),
                onClick = { onIntent(OtherConfigIntent.ShowOverlay(OtherConfigOverlay.DirectLinkUpload)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.block_source_browser),
                description = stringResource(R.string.block_source_browser_summary),
                checked = state.blockSourceBrowser,
                onCheckedChange = { onIntent(OtherConfigIntent.BlockSourceBrowserChanged(it)) }
            )
        }

        SplicedColumnGroup(title = "系统维护与实验功能") {
            SwitchSettingItem(
                title = stringResource(R.string.auto_clear_expired),
                description = stringResource(R.string.auto_clear_expired_summary),
                checked = state.autoClearExpired,
                onCheckedChange = { onIntent(OtherConfigIntent.AutoClearExpiredChanged(it)) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.clear_webview_data),
                description = stringResource(R.string.clear_webview_data_summary),
                onClick = { onIntent(OtherConfigIntent.ShowOverlay(OtherConfigOverlay.ClearWebViewConfirmation)) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.background_battery_optimization_title),
                description = stringResource(
                    if (state.isBatteryIgnored) R.string.battery_optimization_status_ignored
                    else R.string.battery_optimization_status_not_ignored
                ),
                onClick = { onIntent(OtherConfigIntent.ShowOverlay(OtherConfigOverlay.BatteryOptimizationGuide)) }
            )
            InputSettingItem(
                title = stringResource(R.string.source_edit_text_max_line),
                value = state.sourceEditMaxLine.toString(),
                defaultValue = 500.toString(),
                onConfirm = { onIntent(OtherConfigIntent.SourceEditMaxLineChanged(it.toIntOrNull() ?: 500)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.add_to_text_context_menu_t),
                description = stringResource(R.string.add_to_text_context_menu_s),
                checked = state.processText,
                onCheckedChange = { onIntent(OtherConfigIntent.ProcessTextChanged(it)) }
            )
            ClickableSettingItem(
                title = "实验室功能",
                description = "墨水屏显示模式与本地页数估算诊断",
                onClick = onNavigateToLab,
            )
        }

        SplicedColumnGroup(title = "阅读日志与诊断") {
            ClickableSettingItem(
                title = "查看阅读运行日志",
                description = if (embeddedKiyori) {
                    "查看、搜索、复制与清空书源与阅读日志；同步归入 Kiyori「设置 › 日志 › 阅读」"
                } else {
                    "实时查看、搜索、复制与清空书源与阅读运行日志"
                },
                onClick = {
                    val hostIntent = if (embeddedKiyori) {
                        ReaderHost.resolveLogCenterIntent(context, ReaderHost.LOG_SOURCE_READER)
                    } else {
                        null
                    }
                    if (hostIntent != null) {
                        context.startActivity(hostIntent)
                    } else {
                        onIntent(OtherConfigIntent.ShowOverlay(OtherConfigOverlay.AppLog))
                    }
                }
            )
            ClickableSettingItem(
                title = if (embeddedKiyori) "阅读崩溃日志" else stringResource(R.string.crash_log),
                description = if (embeddedKiyori) {
                    "查看或清理阅读进程的崩溃记录；同步归入 Kiyori「设置 › 日志 › 阅读崩溃」"
                } else {
                    "查看或清理阅读进程的崩溃日志记录"
                },
                onClick = {
                    val hostIntent = if (embeddedKiyori) {
                        ReaderHost.resolveLogCenterIntent(context, ReaderHost.LOG_SOURCE_READER_CRASH)
                    } else {
                        null
                    }
                    if (hostIntent != null) {
                        context.startActivity(hostIntent)
                    } else {
                        onIntent(OtherConfigIntent.ShowCrashLogs)
                    }
                }
            )
            SwitchSettingItem(
                title = stringResource(R.string.record_log),
                description = if (embeddedKiyori) {
                    "记录书源与阅读调试日志（仅保存在本机阅读日志目录，不包含正文内容）"
                } else {
                    stringResource(R.string.record_debug_log)
                },
                checked = state.recordLog,
                onCheckedChange = { onIntent(OtherConfigIntent.RecordLogChanged(it)) }
            )
            SwitchSettingItem(
                title = stringResource(R.string.record_heap_dump_t),
                description = stringResource(R.string.record_heap_dump_s),
                checked = state.recordHeapDump,
                onCheckedChange = { onIntent(OtherConfigIntent.RecordHeapDumpChanged(it)) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.save_log),
                description = "打包导出阅读日志、崩溃记录与堆转储到备份目录",
                onClick = { onIntent(OtherConfigIntent.SaveLog) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.create_heap_dump),
                description = "触发内存快照并保存到备份目录用于排查内存问题",
                onClick = { onIntent(OtherConfigIntent.CreateHeapDump) }
            )
        }
    }
}
