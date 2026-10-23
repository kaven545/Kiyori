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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserImageModeSheet(selected: BrowserImageMode, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text("无图模式", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
            Text("设置立即生效；已显示的图片会在刷新后移除。", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
            BrowserImageMode.entries.forEach { mode ->
                Row(Modifier.fillMaxWidth().clickable {
                    WebSessionBrowserSettingsStore.getInstance(context).setImageMode(mode)
                    onDismiss()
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
