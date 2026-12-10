package com.kiyori.feature.extensions.components.dialogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.mcp.MCPLocalServer
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.extensions.components.dialogs.actions.MCPServerDetailsActions
import com.kiyori.feature.extensions.components.dialogs.content.MCPServerConfigContent
import com.kiyori.feature.extensions.components.dialogs.content.MCPServerDetailsContent
import com.kiyori.feature.extensions.components.dialogs.header.MCPServerDetailsHeader
import com.kiyori.feature.extensions.components.dialogs.tabs.MCPServerDetailsTabs
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriModalDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * A dialog that displays detailed information about an MCP server.
 *
 * @param server The MCP server to display details for
 * @param onDismiss Callback to be invoked when the dialog is dismissed
 * @param onInstall Callback to be invoked when the install button is clicked
 * @param onUninstall Callback to be invoked when the uninstall button is clicked
 * @param installedPath 已安装插件的路径，如果未安装则为null
 * @param pluginConfig 插件配置，只在已安装的插件中提供
 * @param onSaveConfig 保存配置回调
 * @param onUpdateConfig 更新配置回调
 * @param mdFontSize Markdown内容的字体大小
 */
@Composable
fun MCPServerDetailsDialog(
        server: MCPLocalServer.PluginMetadata,
        onDismiss: () -> Unit,
        onInstall: (MCPLocalServer.PluginMetadata) -> Unit,
        onUninstall: (MCPLocalServer.PluginMetadata) -> Unit,
        installedPath: String? = null,
        pluginConfig: String = "",
        onSaveConfig: suspend (String) -> Boolean = { false },
        mdFontSize: Float = 14f
) {
    val isInstalled = server.isInstalled
    val screenHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }

    // 添加标签页状态
    var selectedTabIndex by remember { mutableIntStateOf(0) }

    // 本地编辑的配置内容
    var localPluginConfig by remember { mutableStateOf(pluginConfig) }

    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var saveResult by remember { mutableStateOf<Boolean?>(null) }
    var savedConfig by remember { mutableStateOf(pluginConfig) }
    var discardRequested by remember { mutableStateOf(false) }
    var uninstallRequested by remember { mutableStateOf(false) }
    val requestDismiss: () -> Unit = {
        if (!saving) {
            if (localPluginConfig != savedConfig) discardRequested = true else onDismiss()
        }
    }
    KiyoriModalDialog(onDismissRequest = requestDismiss) {
        Surface(
                modifier =
                        Modifier.fillMaxWidth()
                                .widthIn(max = 560.dp)
                                .fillMaxHeight(0.75f)
                                .heightIn(
                                        min = minOf(400.dp, screenHeight * 0.7f),
                                        max = screenHeight * 0.75f
                                )
                                .imePadding(),
                shape = KiyoriUiShapes.dialog,
                color = kiyoriSurfaceColors().popup,
                tonalElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                    // Header (Logo, title, badges, etc.)
                    MCPServerDetailsHeader(server = server, onDismiss = requestDismiss)

                    // Tabs if installed
                    if (isInstalled) {
                        MCPServerDetailsTabs(
                                selectedTabIndex = selectedTabIndex,
                                onTabSelected = { selectedTabIndex = it }
                        )
                    }

                    // Content based on selected tab - Note the paddingBottom to make room for
                    // actions
                    Box(
                            modifier =
                                    Modifier.fillMaxWidth()
                                            .weight(1f)
                    ) {
                        if (!isInstalled || selectedTabIndex == 0) {
                            // Details tab
                            MCPServerDetailsContent(
                                    server = server,
                                    modifier = Modifier.fillMaxSize(), // Fill the available space
                                    mdFontSize = mdFontSize.sp // Pass the font size parameter
                            )
                        } else {
                            // Config tab
                            MCPServerConfigContent(
                                    localPluginConfig = localPluginConfig,
                                    onConfigChanged = { localPluginConfig = it },
                                    installedPath = installedPath,
                                    saving = saving,
                                    saveResult = saveResult,
                                    onSaveConfig = {
                                        if (!saving) {
                                            val draft = localPluginConfig
                                            saving = true
                                            saveResult = null
                                            scope.launch {
                                                try {
                                                    val saved = onSaveConfig(draft)
                                                    saveResult = saved
                                                    if (saved) savedConfig = draft
                                                } catch (cancelled: CancellationException) { throw cancelled }
                                                catch (_: Exception) { saveResult = false }
                                                finally { saving = false }
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize() // Fill the available space
                            )
                        }
                    }

                // 按钮参与实际布局测量，避免大字体下覆盖正文。
                Surface(
                        modifier = Modifier.fillMaxWidth(),
                        tonalElevation = 3.dp, // Slightly elevated
                        shadowElevation = 4.dp // Add shadow for visual separation
                ) {
                    MCPServerDetailsActions(
                            server = server,
                            isInstalled = isInstalled,
                            enabled = !saving,
                            onInstall = onInstall,
                            onUninstall = { if (!saving) uninstallRequested = true }
                    )
                }
            }
        }
    }
    if (discardRequested || uninstallRequested) {
        KiyoriAlertDialog(
            onDismissRequest = { discardRequested = false; uninstallRequested = false },
            title = { Text(stringResource(if (uninstallRequested) R.string.uninstall else R.string.mcp_unsaved_config)) },
            text = { Text(if (uninstallRequested) server.name else stringResource(R.string.mcp_discard_config)) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(R.string.confirm),
                    destructive = uninstallRequested,
                    onClick = {
                        if (uninstallRequested) onUninstall(server) else onDismiss()
                        discardRequested = false
                        uninstallRequested = false
                    },
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = stringResource(R.string.cancel),
                    onClick = { discardRequested = false; uninstallRequested = false },
                )
            }
        )
    }


}
