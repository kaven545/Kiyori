package com.webtoapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.webtoapp.embedded.WebToAppDesign

/** 外观设置直接委托 Kiyori 主进程唯一主题设置页，返回后自动刷新当前快照并退回原页，绝不滞留空白页。 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        WebToAppDesign.HostAppearanceSettings(onBack = onBack)
    }
}
