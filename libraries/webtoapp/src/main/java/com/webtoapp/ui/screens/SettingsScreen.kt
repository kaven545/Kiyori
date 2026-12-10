package com.webtoapp.ui.screens

import androidx.compose.runtime.Composable
import com.webtoapp.embedded.WebToAppDesign

/** 外观设置直接委托 Kiyori 主进程唯一主题设置页，返回后自动刷新当前快照。 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    WebToAppDesign.HostAppearanceSettings(onBack = onBack)
}
