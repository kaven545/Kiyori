package com.kiyori.feature.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.runtime.browser.browser.BrowserImageMode
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSheetActionRow
import com.kiyori.ui.components.KiyoriSheetIconButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserImageModeSheet(selected: BrowserImageMode, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val mistColors = kiyoriMistBackdropColors()
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        Column(Modifier.fillMaxSize()) {
            WebSessionDrawerHeader(
                title = "无图模式",
                leadingIcon = Icons.Outlined.HideImage,
                tone = WebSessionBrowserMenuTone.SETTINGS,
                actions = {
                    KiyoriSheetIconButton(
                        icon = Icons.Outlined.Close,
                        contentDescription = "关闭无图设置",
                        onClick = dismissDrawer,
                    )
                },
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "设置立即生效；已显示的图片会在刷新后移除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    BrowserImageMode.entries.forEachIndexed { index, mode ->
                        KiyoriSheetActionRow(
                            title = mode.label,
                            subtitle = mode.description,
                            selected = selected == mode,
                            onClick = {
                                WebSessionBrowserSettingsStore.getInstance(context).setImageMode(mode)
                                dismissDrawer()
                            },
                        )
                        if (index != BrowserImageMode.entries.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                thickness = KiyoriSurfaceTokens.outlineWidth,
                                color = mistColors.rowDivider,
                            )
                        }
                    }
                }
            }
        }
    }
}
