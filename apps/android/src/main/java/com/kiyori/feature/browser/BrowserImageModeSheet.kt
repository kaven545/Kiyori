package com.kiyori.feature.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.runtime.browser.browser.BrowserImageMode
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSheetActionRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserImageModeSheet(selected: BrowserImageMode, onDismiss: () -> Unit) {
    val context = LocalContext.current
    KiyoriBrowserTheme {
        val mistColors = kiyoriMistBackdropColors()
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "无图模式",
                onClose = dismissDrawer,
                compact = true,
                scrollableContent = true,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KiyoriInlineNotice(
                        title = "即时生效说明",
                        message = "切换后立即生效；当前页面已加载的图片会在刷新后移除。",
                        icon = Icons.Outlined.Info,
                        tone = KiyoriSemanticTone.BLUE,
                    )
                    KiyoriGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        BrowserImageMode.entries.forEachIndexed { index, mode ->
                            val (icon, tone) = when (mode) {
                                BrowserImageMode.WIFI_ONLY -> Icons.Outlined.Wifi to KiyoriSemanticTone.BLUE
                                BrowserImageMode.ALWAYS -> Icons.Outlined.HideImage to KiyoriSemanticTone.ORANGE
                                BrowserImageMode.OFF -> Icons.Outlined.Image to KiyoriSemanticTone.GREEN
                            }
                            KiyoriSheetActionRow(
                                title = mode.label,
                                subtitle = mode.description,
                                icon = icon,
                                iconTone = tone,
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
}
