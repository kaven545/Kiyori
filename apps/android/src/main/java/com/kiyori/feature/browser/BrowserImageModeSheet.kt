package com.kiyori.feature.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.runtime.browser.browser.BrowserImageMode
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserImageModeSheet(selected: BrowserImageMode, onDismiss: () -> Unit) {
    val context = LocalContext.current
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        Column(Modifier.fillMaxSize()) {
            WebSessionDrawerHeader("无图模式", Icons.Outlined.HideImage, WebSessionBrowserMenuTone.SETTINGS,
                actions = { IconButton(onClick = dismissDrawer) { Icon(Icons.Outlined.Close, "关闭无图设置") } })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text("设置立即生效；已显示的图片会在刷新后移除。", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
            BrowserImageMode.entries.forEach { mode ->
                Row(Modifier.fillMaxWidth().clickable {
                    WebSessionBrowserSettingsStore.getInstance(context).setImageMode(mode)
                    dismissDrawer()
                }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected == mode, onClick = null)
                    Column(Modifier.padding(start = 16.dp).weight(1f)) {
                        Text(mode.label, style = MaterialTheme.typography.titleMedium)
                        Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            }
        }
    }
}
