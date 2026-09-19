package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WebSessionBrowserWindowCountIcon
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.KiyoriBrowserTheme

/** 与 FileManagerTopBar 使用同一主题、字号、默认高度和返回按钮；安全区由工作台外层消费一次。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentTopBar(title: String, onBack: () -> Unit, backEnabled: Boolean = true,
    subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    KiyoriBrowserTheme {
        TopAppBar(windowInsets = WindowInsets(0, 0, 0, 0),
            title = { Column {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } },
            navigationIcon = { IconButton(onClick = onBack, enabled = backEnabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            actions = actions)
    }
}

@Composable
internal fun DocumentLibraryTopBar(count: Int, onBack: () -> Unit, onSearch: () -> Unit,
    onSettings: () -> Unit, onWindows: () -> Unit, backEnabled: Boolean) {
    KiyoriBrowserTheme {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = backEnabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
            Surface(Modifier.weight(1f), shape = KiyoriUiShapes.field, color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface)) {
                Row(Modifier.clickable(role = Role.Button, onClick = onSearch).heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("搜索文档", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "文档工作台设置") }
            IconButton(onClick = onWindows, modifier = Modifier.semantics { contentDescription = "已打开，${count} 份文档" }) {
                WebSessionBrowserWindowCountIcon(count)
            }
        }
    }
}
