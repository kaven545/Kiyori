package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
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
