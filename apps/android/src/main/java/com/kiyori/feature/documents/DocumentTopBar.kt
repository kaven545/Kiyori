package com.kiyori.feature.documents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.app.ai.shell.KiyoriFileSearchTopBar
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.browser.chrome.WebSessionBrowserWindowCountIcon

/** 与 FileManagerTopBar 使用同一主题、字号、默认高度和返回按钮；安全区由外层消费一次或通过 [windowInsets] 传入。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentTopBar(
    title: String,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
    subtitle: String? = null,
    inheritTheme: Boolean = false,
    windowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    containerColorOverride: androidx.compose.ui.graphics.Color? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val bar: @Composable () -> Unit = {
        val mist = kiyoriMistBackdropColors()
        val resolvedContainerColor = containerColorOverride
            ?: if (inheritTheme) MaterialTheme.colorScheme.surface else mist.chromeFill
        androidx.compose.material3.Surface(
            color = resolvedContainerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column {
                TopAppBar(
                    windowInsets = windowInsets,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    title = {
                        Column {
                            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            subtitle?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = { IconButton(onClick = onBack, enabled = backEnabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(KiyoriSearchGeometry.icon.dp)) } },
                    actions = { com.kiyori.ui.components.KiyoriTopBarActions(content = actions) },
                )
                val dividerColor = if (inheritTheme && resolvedContainerColor.luminance() < 0.5f) {
                    Color.White.copy(alpha = 0.10f)
                } else {
                    mist.chromeHairline
                }
                HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = dividerColor)
            }
        }
    }
    if (inheritTheme) bar() else KiyoriBrowserTheme(content = bar)
}

@Composable
internal fun DocumentLibraryTopBar(count: Int, onBack: () -> Unit, onSearch: () -> Unit,
    onWindows: () -> Unit, backEnabled: Boolean) {
    KiyoriBrowserTheme {
        KiyoriFileSearchTopBar(onBack, "返回", backEnabled,
            trailingAction = { DocumentOpenedButton(count, onWindows) }) {
            Row(Modifier.clickable(role = Role.Button, onClick = onSearch).heightIn(min = KiyoriSearchGeometry.fieldHeight.dp).padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("搜索文档", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun DocumentOpenedButton(count: Int, onClick: () -> Unit) {
    IconButton(onClick, modifier = Modifier.semantics { contentDescription = "已打开，${count} 份文档" }) {
        WebSessionBrowserWindowCountIcon(count, Modifier.size(KiyoriSearchGeometry.icon.dp))
    }
}
