package com.kiyori.app.ai.shell

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.extensions.screens.ScriptPackageCatalogEntry
import com.kiyori.feature.extensions.screens.buildScriptPackageCatalog
import com.kiyori.feature.extensions.screens.resolvePackageCategoryVisual
import com.kiyori.feature.extensions.screens.toImageVector
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.network.KiyoriExternalNetworkRouteState
import com.kiyori.platform.network.KiyoriMihomoProbePhase
import com.kiyori.platform.network.KiyoriMihomoRuntimePhase
import com.kiyori.platform.network.KiyoriNetworkConnectionMode
import com.kiyori.platform.network.KiyoriNetworkErrorCode
import com.kiyori.platform.network.KiyoriNetworkException
import com.kiyori.platform.network.KiyoriNetworkOverrideMode
import com.kiyori.platform.network.KiyoriNetworkProxyConfig
import com.kiyori.platform.network.KiyoriNetworkProxyLogEntry
import com.kiyori.platform.network.KiyoriNetworkProxyLogLevel
import com.kiyori.platform.network.KiyoriNetworkProxyLogStore
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkProxyPolicy
import com.kiyori.platform.network.KiyoriNetworkProxyRule
import com.kiyori.platform.network.KiyoriNetworkProxyStoreState
import com.kiyori.platform.network.KiyoriNetworkRuleMode
import com.kiyori.platform.network.KiyoriNetworkRuleType
import com.kiyori.platform.network.KiyoriNetworkSettingsAppliedException
import com.kiyori.platform.network.KiyoriProxySubscription
import com.kiyori.platform.network.KiyoriSubscriptionSourceType
import com.kiyori.platform.network.MihomoConfigSanitizer
import com.kiyori.platform.network.MihomoNodeTestResult
import com.kiyori.platform.network.MihomoNodeTestStatus
import com.kiyori.platform.network.MihomoProxyGroupSummary
import com.kiyori.platform.network.MihomoRuntimeGroupState
import com.kiyori.platform.network.MihomoRuntimeNodeState
import com.kiyori.platform.network.isKiyoriNetworkRulePatternValid
import com.kiyori.runtime.extensions.toolpkg.PackageManager as ToolPackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDetailDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "KiyoriNetworkProxyPage"
internal const val NETWORK_PROXY_NODE_SELECTION_TITLE = "节点选择"
internal const val NETWORK_PROXY_HEADER_ACTION_WIDTH_DP = KiyoriTopBarGeometry.action * 2

private enum class NetworkProxyPageSection(
    val title: String,
) {
    OVERVIEW("网络代理"),
    CURRENT_NODE(NETWORK_PROXY_NODE_SELECTION_TITLE),
    SUBSCRIPTIONS("订阅管理"),
    RULES("规则管理"),
    SCRIPTS("脚本规则"),
    LOGS("代理日志"),
}

internal enum class NetworkProxyNodeSort(
    val label: String,
) {
    DEFAULT("默认"),
    NAME("名称"),
    DELAY("延迟"),
}

private enum class NetworkProxyOperationArea {
    STATUS,
    SUBSCRIPTIONS,
    ROUTING,
    GROUPS,
    SCRIPTS,
    LOGS,
    ADVANCED,
}

private data class NetworkProxyOperation(
    val id: String,
    val area: NetworkProxyOperationArea,
    val label: String,
)

private data class NetworkProxyFeedback(
    val area: NetworkProxyOperationArea,
    val message: String,
    val isError: Boolean,
)

private data class NetworkProxyModeOption(
    val label: String,
    val description: String,
    val mode: KiyoriNetworkOverrideMode,
)

private sealed interface SubscriptionEditor {
    data object AddUrl : SubscriptionEditor

    data class Edit(val subscriptionId: String) : SubscriptionEditor
}

private sealed interface YamlImportTarget {
    data object Add : YamlImportTarget

    data class Replace(val subscriptionId: String) : YamlImportTarget
}

private sealed interface ModeSelection {
    data class Script(
        val packageName: String,
        val displayName: String,
    ) : ModeSelection
}

private sealed interface CustomRuleEditor {
    data object Add : CustomRuleEditor

    data class Edit(val ruleId: String) : CustomRuleEditor
}

private data class SubscriptionRuleEditor(
    val subscriptionId: String,
    val ruleIndex: Int,
)

private data class SelectedYaml(
    val displayName: String,
    val text: String,
)

private val networkProxyModeOptions =
    listOf(
        NetworkProxyModeOption("跟随模式", "使用上方代理模式", KiyoriNetworkOverrideMode.INHERIT),
        NetworkProxyModeOption("直连", "绕过 Kiyori 内嵌 Mihomo；仍受系统 VPN 影响", KiyoriNetworkOverrideMode.DIRECT),
        NetworkProxyModeOption("代理", "经过内嵌 Mihomo，并使用上方代理模式", KiyoriNetworkOverrideMode.PROXY),
    )

@Composable
internal fun KiyoriNetworkProxySettingsPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 页面弹窗与折叠正文是兄弟节点；在入口提供主题，避免弹窗读取未提供的设置颜色。
    KiyoriSettingsTheme {
        KiyoriNetworkProxySettingsPageContent(onBack, modifier)
    }
}

@Composable
private fun KiyoriNetworkProxySettingsPageContent(
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { KiyoriNetworkProxyManager.getInstance(context) }
    val storeState by manager.configState.collectAsState()
    val runtimeState by manager.runtimeState.collectAsState()
    val probeState by manager.probeState.collectAsState()
    val proxyLogs by manager.logEntries.collectAsState()
    val droppedLogCount by manager.droppedEntryCount.collectAsState()
    val externalRouteState by manager.externalNetworkRouteState.collectAsState()
    val config = (storeState as? KiyoriNetworkProxyStoreState.Ready)?.config
    val activeSubscription = config?.let(KiyoriNetworkProxyPolicy::activeSubscription)

    var activeOperation by remember { mutableStateOf<NetworkProxyOperation?>(null) }
    var feedback by remember { mutableStateOf<NetworkProxyFeedback?>(null) }
    var subscriptionEditor by remember { mutableStateOf<SubscriptionEditor?>(null) }
    var editorName by remember { mutableStateOf("") }
    var editorUrl by remember { mutableStateOf("") }
    var editorUrlVisible by remember { mutableStateOf(false) }
    var yamlImportTarget by remember { mutableStateOf<YamlImportTarget?>(null) }
    var subscriptionActionsId by remember { mutableStateOf<String?>(null) }
    var deleteSubscriptionId by remember { mutableStateOf<String?>(null) }
    var resetDialogVisible by remember { mutableStateOf(false) }
    var clearLogDialogVisible by remember { mutableStateOf(false) }
    var pendingLogExportText by remember { mutableStateOf<String?>(null) }
    var pendingModeSelection by remember { mutableStateOf<ModeSelection?>(null) }
    var discoveredScriptCatalog by remember {
        mutableStateOf<List<ScriptPackageCatalogEntry>>(emptyList())
    }
    var scriptCatalogRefreshing by remember { mutableStateOf(false) }
    var scriptCatalogLoaded by remember { mutableStateOf(false) }
    var customRuleEditor by remember { mutableStateOf<CustomRuleEditor?>(null) }
    var customRulePattern by remember { mutableStateOf("") }
    var customRuleType by remember { mutableStateOf(KiyoriNetworkRuleType.DOMAIN) }
    var customRuleMode by remember { mutableStateOf(KiyoriNetworkRuleMode.PROXY) }
    var customRuleTypeMenuVisible by remember { mutableStateOf(false) }
    var deleteCustomRuleId by remember { mutableStateOf<String?>(null) }
    var subscriptionRuleEditor by remember { mutableStateOf<SubscriptionRuleEditor?>(null) }
    var subscriptionRuleText by remember { mutableStateOf("") }
    var pageSection by remember { mutableStateOf(NetworkProxyPageSection.OVERVIEW) }
    var selectedGroupTabName by remember { mutableStateOf<String?>(null) }
    var nodeSearchQuery by remember { mutableStateOf("") }
    var nodeSort by remember { mutableStateOf(NetworkProxyNodeSort.DEFAULT) }
    var nodeSortMenuVisible by remember { mutableStateOf(false) }
    var ruleSearchQuery by remember { mutableStateOf("") }
    var scriptSearchQuery by remember { mutableStateOf("") }
    var logSearchQuery by remember { mutableStateOf("") }
    var logFilter by remember { mutableStateOf(NetworkProxyLogFilter.ALL) }
    var logSourceFilter by remember { mutableStateOf<String?>(null) }
    var logStreamPaused by remember { mutableStateOf(false) }
    var pausedLogSnapshot by remember { mutableStateOf<List<KiyoriNetworkProxyLogEntry>>(emptyList()) }
    var logActionsMenuVisible by remember { mutableStateOf(false) }
    var selectedLogEntry by remember { mutableStateOf<KiyoriNetworkProxyLogEntry?>(null) }

    val controlsEnabled = config != null && activeOperation == null
    val activeRuntimeGroups =
        runtimeState.groups.takeIf { groups -> runtimeState.subscriptionId == activeSubscription?.id }
            .orEmpty()
    val activeProxySelection =
        activeSubscription?.let { subscription ->
            resolveActiveProxySelection(subscription, activeRuntimeGroups)
        }

    val sectionSubscription = activeSubscription
    val sectionGroups = sectionSubscription?.let(::subscriptionGroups).orEmpty()
    val selectedGroupTab =
        sectionGroups.firstOrNull { group -> group.name == selectedGroupTabName }
            ?: sectionGroups.firstOrNull()

    BackHandler(enabled = pageSection != NetworkProxyPageSection.OVERVIEW) {
        pageSection = NetworkProxyPageSection.OVERVIEW
    }

    LaunchedEffect(pageSection) {
        nodeSortMenuVisible = false
        logActionsMenuVisible = false
        nodeSearchQuery = ""
        ruleSearchQuery = ""
        scriptSearchQuery = ""
        logSearchQuery = ""
        logSourceFilter = null
        logStreamPaused = false
        pausedLogSnapshot = emptyList()
    }

    LaunchedEffect(sectionSubscription?.id) {
        selectedGroupTabName = null
        nodeSearchQuery = ""
    }

    fun refreshScriptCatalog() {
        if (scriptCatalogRefreshing) return
        scope.launch {
            scriptCatalogRefreshing = true
            try {
                val (packages, enabledPackageNames) = withContext(Dispatchers.IO) {
                        val packageManager =
                            ToolPackageManager.getInstance(
                                context,
                                AIToolHandler.getInstance(context),
                            )
                        val available = packageManager.getAvailablePackages(forceRefresh = true)
                        val installedScripts =
                            available.filterKeys { packageName ->
                                !packageManager.isToolPkgContainer(packageName) &&
                                    !packageManager.isToolPkgSubpackage(packageName)
                            }
                        val currentConfig = manager.currentConfig()
                        val staleRules = currentConfig.scriptModes.keys - installedScripts.keys
                        if (staleRules.isNotEmpty()) {
                            manager.updateConfig { config ->
                                config.copy(scriptModes = config.scriptModes - staleRules)
                            }
                        }
                        installedScripts to packageManager.getEnabledPackageNames().toSet()
                    }
                discoveredScriptCatalog =
                    buildScriptPackageCatalog(
                        packages = packages,
                        enabledPackageNames = enabledPackageNames,
                        context = context,
                    )
                scriptCatalogLoaded = true
            } catch (error: Exception) {
                KiyoriLogger.e(TAG, "Failed to load installed script packages", error)
                feedback =
                    NetworkProxyFeedback(
                        NetworkProxyOperationArea.SCRIPTS,
                        "脚本清单读取失败，请稍后重试。",
                        isError = true,
                    )
            } finally {
                scriptCatalogRefreshing = false
            }
        }
    }

    fun runOperation(
        operation: NetworkProxyOperation,
        successMessage: String,
        onSuccess: () -> Unit = {},
        block: suspend () -> Unit,
    ) {
        if (activeOperation != null) return
        scope.launch {
            activeOperation = operation
            feedback = null
            try {
                withContext(Dispatchers.IO) { block() }
                feedback = NetworkProxyFeedback(operation.area, successMessage, isError = false)
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: KiyoriNetworkSettingsAppliedException) {
                feedback =
                    NetworkProxyFeedback(
                        operation.area,
                        "设置已保存，但代理运行未生效：${networkProxyUserMessage(error.runtimeFailure)}",
                        isError = true,
                    )
                onSuccess()
            } catch (error: KiyoriNetworkException) {
                feedback =
                    NetworkProxyFeedback(
                        operation.area,
                        networkProxyUserMessage(error),
                        isError = true,
                    )
                KiyoriLogger.e(TAG, "Proxy operation ${operation.id} failed with ${error.code.name}")
            } catch (error: Exception) {
                feedback =
                    NetworkProxyFeedback(
                        operation.area,
                        unexpectedOperationMessage(operation.area),
                        isError = true,
                    )
                KiyoriLogger.e(
                    TAG,
                    "Proxy operation ${operation.id} failed with ${error::class.java.simpleName}",
                )
            } finally {
                activeOperation = null
            }
        }
    }

    fun openSubscriptionEditor(editor: SubscriptionEditor) {
        feedback = null
        subscriptionEditor = editor
        editorUrlVisible = false
        when (editor) {
            SubscriptionEditor.AddUrl -> {
                editorName = ""
                editorUrl = ""
            }
            is SubscriptionEditor.Edit -> {
                val subscription = config?.subscriptions?.firstOrNull { it.id == editor.subscriptionId }
                editorName = subscription?.displayName.orEmpty()
                editorUrl = subscription?.subscriptionUrl.orEmpty()
            }
        }
    }

    fun openCustomRuleEditor(editor: CustomRuleEditor) {
        customRuleEditor = editor
        when (editor) {
            CustomRuleEditor.Add -> {
                customRulePattern = ""
                customRuleType = KiyoriNetworkRuleType.DOMAIN
                customRuleMode = KiyoriNetworkRuleMode.PROXY
            }
            is CustomRuleEditor.Edit -> {
                val rule = config?.customRules?.firstOrNull { it.id == editor.ruleId }
                customRulePattern = rule?.pattern.orEmpty()
                customRuleType = rule?.type ?: KiyoriNetworkRuleType.DOMAIN
                customRuleMode = rule?.mode ?: KiyoriNetworkRuleMode.PROXY
            }
        }
    }

    fun openSubscriptionRuleEditor(subscriptionId: String, ruleIndex: Int, rawRule: String) {
        subscriptionRuleEditor = SubscriptionRuleEditor(subscriptionId, ruleIndex)
        subscriptionRuleText = rawRule
    }

    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val target = yamlImportTarget
            yamlImportTarget = null
            if (uri == null || target == null) return@rememberLauncherForActivityResult
            val operation = NetworkProxyOperation("yaml_import", NetworkProxyOperationArea.SUBSCRIPTIONS, "正在识别、校验并保存订阅文件")
            runOperation(
                operation = operation,
                successMessage = if (target is YamlImportTarget.Add) "订阅已加入订阅库，请查看格式及节点统计。" else "本地订阅已更新。",
            ) {
                val selected = withContext(Dispatchers.IO) { readNetworkProxyYaml(context, uri) }
                when (target) {
                    YamlImportTarget.Add -> {
                        manager.addLocalYaml(selected.text, selected.displayName)
                    }
                    is YamlImportTarget.Replace -> {
                        manager.replaceLocalSubscription(target.subscriptionId, selected.text, selected.displayName)
                    }
                }
            }
        }

    val logExportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
            val text = pendingLogExportText
            pendingLogExportText = null
            if (uri == null || text == null) return@rememberLauncherForActivityResult
            runOperation(
                NetworkProxyOperation("export_log", NetworkProxyOperationArea.LOGS, "正在导出代理日志"),
                "代理日志已导出。",
            ) {
                withContext(Dispatchers.IO) { writeNetworkProxyLog(context, uri, text) }
            }
        }

    key(pageSection) {
        KiyoriCollapsingSettingsPage(
            title = pageSection.title,
            onBack = {
                if (pageSection == NetworkProxyPageSection.OVERVIEW) onBack() else pageSection = NetworkProxyPageSection.OVERVIEW
            },
            modifier = modifier,
            headerActionWidth = NETWORK_PROXY_HEADER_ACTION_WIDTH_DP.dp,
            headerAction = {
                if (
                    pageSection == NetworkProxyPageSection.CURRENT_NODE &&
                        sectionSubscription != null &&
                        selectedGroupTab != null
                ) {
                    val headerSubscription = sectionSubscription
                    val headerGroup = selectedGroupTab
                    Row {
                        KiyoriTopBarIconButton(
                            enabled = controlsEnabled,
                            onClick = {
                                runOperation(
                                    NetworkProxyOperation("test_group_header", NetworkProxyOperationArea.GROUPS, "正在测试 ${groupDisplayName(headerGroup.name)}"),
                                    "${groupDisplayName(headerGroup.name)} 测速完成。",
                                ) { manager.testSubscriptionGroup(headerSubscription.id, headerGroup.name) }
                            },
                        ) {
                            if (activeOperation?.id == "test_group_header") {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Speed, contentDescription = "测速当前分组")
                            }
                        }
                        Box {
                            KiyoriTopBarIconButton(
                                enabled = controlsEnabled,
                                onClick = { nodeSortMenuVisible = true },
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "节点排序")
                            }
                            DropdownMenu(
                                expanded = nodeSortMenuVisible,
                                onDismissRequest = { nodeSortMenuVisible = false },
                            ) {
                                NetworkProxyNodeSort.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        onClick = {
                                            nodeSort = option
                                            nodeSortMenuVisible = false
                                        },
                                        trailingIcon = {
                                            if (nodeSort == option) {
                                                Icon(Icons.Default.Check, contentDescription = "当前排序")
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                if (pageSection == NetworkProxyPageSection.LOGS) {
                    Row {
                        KiyoriTopBarIconButton(
                            enabled = proxyLogs.isNotEmpty() && activeOperation == null,
                            onClick = {
                                runOperation(
                                    NetworkProxyOperation("copy_log", NetworkProxyOperationArea.LOGS, "正在复制代理日志"),
                                    "全部代理日志已复制（共 ${proxyLogs.size} 条）。",
                                ) {
                                    context.copyPlainTextToClipboard("Kiyori 代理日志", manager.exportLogText())
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "复制全部代理日志")
                        }
                        Box {
                            KiyoriTopBarIconButton(
                                enabled = activeOperation == null,
                                onClick = { logActionsMenuVisible = true },
                            ) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "代理日志更多操作")
                            }
                            DropdownMenu(
                                expanded = logActionsMenuVisible,
                                onDismissRequest = { logActionsMenuVisible = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("导出全部日志") },
                                    leadingIcon = { Icon(Icons.Outlined.SaveAlt, contentDescription = null) },
                                    enabled = proxyLogs.isNotEmpty(),
                                    onClick = {
                                        logActionsMenuVisible = false
                                        pendingLogExportText = manager.exportLogText()
                                        val timestamp =
                                            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                                        logExportLauncher.launch("kiyori-network-proxy-$timestamp.txt")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (logStreamPaused) "恢复实时刷新" else "暂停实时刷新") },
                                    leadingIcon = {
                                        Icon(
                                            if (logStreamPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        logActionsMenuVisible = false
                                        if (logStreamPaused) {
                                            logStreamPaused = false
                                            pausedLogSnapshot = emptyList()
                                        } else {
                                            pausedLogSnapshot = proxyLogs
                                            logStreamPaused = true
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "清空全部日志",
                                            color = if (proxyLogs.isNotEmpty()) MaterialTheme.colorScheme.error else LocalKiyoriSettingsColors.current.secondaryText,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = null,
                                            tint = if (proxyLogs.isNotEmpty()) MaterialTheme.colorScheme.error else LocalKiyoriSettingsColors.current.secondaryText,
                                        )
                                    },
                                    enabled = proxyLogs.isNotEmpty(),
                                    onClick = {
                                        logActionsMenuVisible = false
                                        clearLogDialogVisible = true
                                    },
                                )
                            }
                        }
                    }
                }
                if (pageSection == NetworkProxyPageSection.SCRIPTS) {
                    KiyoriTopBarIconButton(
                        enabled = controlsEnabled && !scriptCatalogRefreshing,
                        onClick = { refreshScriptCatalog() },
                    ) {
                        if (scriptCatalogRefreshing) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新脚本")
                        }
                    }
                }
            },
        ) {
        if (pageSection == NetworkProxyPageSection.OVERVIEW) {
            item(key = "network_proxy_overview_status") {
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.kiyori_network_proxy_title),
                    description = stringResource(R.string.kiyori_network_proxy_summary),
                ) {
                    KiyoriSettingsRow(
                        title = stringResource(R.string.kiyori_network_proxy_enable),
                        description = networkProxyRuntimeDescription(
                            config,
                            runtimeState.phase,
                            activeSubscription,
                            externalRouteState,
                        ),
                        kind = KiyoriSettingsRowKind.TOGGLE,
                        icon = Icons.Default.VpnKey,
                        iconTone = KiyoriSemanticTone.CYAN,
                        checked = config?.enabled == true,
                        enabled = controlsEnabled && (config.enabled || KiyoriNetworkProxyPolicy.canEnable(config)),
                        onClick = {
                            val nextEnabled = config?.enabled != true
                            runOperation(
                                NetworkProxyOperation("toggle_enabled", NetworkProxyOperationArea.STATUS, "正在保存并应用代理状态"),
                                if (nextEnabled) "应用内代理已开启。" else "应用内代理已关闭。",
                            ) { manager.updateConfig { current -> current.copy(enabled = nextEnabled) } }
                        },
                    )
                    config?.let { KiyoriSystemVpnSettings(manager, it, controlsEnabled) }
                    val currentNodeName = activeProxySelection?.selectedItemName?.takeIf(String::isNotBlank)
                    val currentNodeChain = activeProxySelection?.chain?.dropLast(1).orEmpty()
                    if (runtimeState.phase == KiyoriMihomoRuntimePhase.RUNNING || externalRouteState.isActiveForApp || (config?.enabled == true && currentNodeName != null)) {
                        val badgeColors = when {
                            externalRouteState.isActiveForApp -> KiyoriSemanticTone.ORANGE.resolveColors()
                            runtimeState.phase == KiyoriMihomoRuntimePhase.RUNNING -> KiyoriSemanticTone.GREEN.resolveColors()
                            else -> KiyoriSemanticTone.BLUE.resolveColors()
                        }
                        val canOpenNodes = controlsEnabled && activeSubscription != null
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = badgeColors.container.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                                .clip(KiyoriUiShapes.control)
                                .then(
                                    if (canOpenNodes) {
                                        Modifier.clickable(role = Role.Button) {
                                            selectedGroupTabName = activeProxySelection?.finalGroupName
                                            pageSection = NetworkProxyPageSection.CURRENT_NODE
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.size(8.dp).background(badgeColors.icon, CircleShape))
                                    Text(
                                        text = when {
                                            externalRouteState.isActiveForApp ->
                                                "${externalSystemRouteLabel(externalRouteState)}接管中 · 内嵌配置已保留"
                                            runtimeState.phase == KiyoriMihomoRuntimePhase.RUNNING ->
                                                buildString {
                                                    append("Mihomo 运行中")
                                                    runtimeState.mixedPort?.let { append(" · 127.0.0.1:$it") }
                                                }
                                            else -> "应用内代理已启用"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = badgeColors.icon,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (!externalRouteState.isActiveForApp && currentNodeName != null) {
                                    Text(
                                        text = "当前节点：$currentNodeName",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LocalKiyoriSettingsColors.current.primaryText,
                                    )
                                    if (currentNodeChain.isNotEmpty()) {
                                        Text(
                                            text = "策略路径：${currentNodeChain.joinToString(" → ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LocalKiyoriSettingsColors.current.secondaryText,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    KiyoriSettingsDivider()
                    Text(
                        text = "代理模式",
                        color = LocalKiyoriSettingsColors.current.primaryText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 18.dp, top = 14.dp, end = 18.dp),
                    )
                    Text(
                        text = "规则按域名细分；全局让 Kiyori 请求统一进入当前策略组；直连不经过内嵌 Mihomo。",
                        color = LocalKiyoriSettingsColors.current.secondaryText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 18.dp, top = 4.dp, end = 18.dp),
                    )
                    NetworkProxySegmentedMode(
                        selected = config?.defaultMode ?: KiyoriNetworkConnectionMode.DIRECT,
                        enabled = controlsEnabled,
                        onSelect = { mode ->
                            runOperation(
                                NetworkProxyOperation("default_mode", NetworkProxyOperationArea.ROUTING, "正在保存代理模式"),
                                "代理模式已保存。",
                            ) { manager.updateConfig { it.copy(defaultMode = mode) } }
                        },
                    )
                    NetworkProxyOperationFeedback(NetworkProxyOperationArea.STATUS, activeOperation, feedback, runtimeState.phase == KiyoriMihomoRuntimePhase.ERROR)
                    NetworkProxyOperationFeedback(NetworkProxyOperationArea.ROUTING, activeOperation, feedback, false)
                }
            }
            item(key = "network_proxy_overview_connections") {
                KiyoriSettingsGroupSection(
                    title = "连接范围",
                    description = "进入对应子页面管理节点选择、订阅、规则和脚本规则。",
                ) {
                    val nodeSelectionDescription =
                        activeProxySelection?.let { selection ->
                            buildString {
                                append("当前：")
                                append(selection.selectedItemName ?: selection.chain.lastOrNull() ?: "未选择")
                                if (selection.chain.size > 1) {
                                    append(" · ")
                                    append(selection.chain.dropLast(1).joinToString(" → "))
                                }
                            }
                        } ?: "选择当前订阅中的策略组和节点"
                    KiyoriSettingsRow(
                        title = NETWORK_PROXY_NODE_SELECTION_TITLE,
                        description = nodeSelectionDescription,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Default.Speed,
                        iconTone = KiyoriSemanticTone.GREEN,
                        enabled = controlsEnabled,
                        onClick = {
                            selectedGroupTabName = activeProxySelection?.finalGroupName
                            pageSection = NetworkProxyPageSection.CURRENT_NODE
                        },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "订阅管理",
                        description = activeSubscription?.let(::subscriptionDescription) ?: "尚未导入 Clash / Mihomo 订阅",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Default.Cloud,
                        iconTone = KiyoriSemanticTone.CYAN,
                        value = activeSubscription?.displayName,
                        enabled = controlsEnabled,
                        onClick = { pageSection = NetworkProxyPageSection.SUBSCRIPTIONS },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "规则管理",
                        description =
                            activeSubscription?.let { subscription ->
                                "订阅规则 ${subscription.summary.ruleCount} 条 · 自定义规则 ${config.customRules.size} 条"
                            } ?: "自定义规则 ${config?.customRules?.size ?: 0} 条；导入订阅后读取订阅规则",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Tune,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        value = config?.customRules?.size?.takeIf { it > 0 }?.let { "$it 条自定义" },
                        enabled = controlsEnabled,
                        onClick = { pageSection = NetworkProxyPageSection.RULES },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "脚本规则",
                        description =
                            when {
                                scriptCatalogRefreshing -> "正在读取已安装脚本…"
                                !scriptCatalogLoaded -> "进入后读取已安装的传统脚本"
                                discoveredScriptCatalog.isEmpty() -> "当前没有已安装的传统脚本"
                                else -> "已发现 ${discoveredScriptCatalog.size} 个脚本，已配置 ${config?.scriptModes?.size ?: 0} 个规则"
                            },
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Code,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        value = config?.scriptModes?.size?.takeIf { it > 0 }?.let { "$it 个覆盖" },
                        enabled = controlsEnabled,
                        onClick = {
                            refreshScriptCatalog()
                            pageSection = NetworkProxyPageSection.SCRIPTS
                        },
                    )
                }
            }
            item(key = "network_proxy_overview_advanced") {
                KiyoriSettingsGroupSection(
                    title = "网络选项",
                    description = "系统 VPN 或 Android HTTP/PAC 代理接管时暂停内嵌代理；外部路由关闭后自动恢复。",
                ) {
                    KiyoriSettingsRow(
                        title = "代理日志",
                        description =
                            if (proxyLogs.isEmpty()) {
                                "当前进程暂无代理日志"
                            } else {
                                "当前进程最近 ${proxyLogs.size} 条脱敏记录"
                            },
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Default.Description,
                        iconTone = KiyoriSemanticTone.BLUE,
                        value = proxyLogs.lastOrNull()?.let { proxyLogLevelLabel(it.level) },
                        enabled = activeOperation == null,
                        onClick = { pageSection = NetworkProxyPageSection.LOGS },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "代理局域网地址",
                        description = "私有地址不再直连，交由内嵌核心按当前模式处理",
                        kind = KiyoriSettingsRowKind.TOGGLE,
                        icon = Icons.Outlined.Wifi,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        checked = config?.proxyPrivateNetworks == true,
                        enabled = controlsEnabled,
                        onClick = {
                            runOperation(
                                NetworkProxyOperation("private_networks", NetworkProxyOperationArea.ADVANCED, "正在保存局域网路由"),
                                "局域网路由设置已保存。",
                            ) { manager.updateConfig { it.copy(proxyPrivateNetworks = !it.proxyPrivateNetworks) } }
                        },
                    )
                    KiyoriSettingsDivider()
                    Text(
                        text =
                            if (externalRouteState.isActiveForApp) {
                                "已检测到${externalSystemRouteLabel(externalRouteState)}：Kiyori 请求遵循 Android 系统路由，内嵌代理配置保留；外部路由关闭后自动恢复。"
                            } else {
                                "当系统 VPN 实际作用于 Kiyori，或 Android 配置 HTTP/PAC 代理时，应用会自动暂停内嵌代理并使用系统路由；所有外部路由关闭后自动恢复。按应用分流且排除 Kiyori 的 VPN 不会触发暂停。"
                            },
                        color = LocalKiyoriSettingsColors.current.secondaryText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "重置网络代理",
                        description = "停止核心并删除订阅、模块规则和加密配置",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Delete,
                        iconTone = KiyoriSemanticTone.RED,
                        enabled = activeOperation == null,
                        onClick = { resetDialogVisible = true },
                    )
                    NetworkProxyOperationFeedback(NetworkProxyOperationArea.ADVANCED, activeOperation, feedback, false)
                }
            }
        }

        if (pageSection == NetworkProxyPageSection.LOGS) {
            val activeLogs = if (logStreamPaused) pausedLogSnapshot else proxyLogs
            val bufferedDelta = if (logStreamPaused) (proxyLogs.size - pausedLogSnapshot.size).coerceAtLeast(0) else 0
            val infoCount = activeLogs.count { it.level == KiyoriNetworkProxyLogLevel.INFO }
            val warningCount = activeLogs.count { it.level == KiyoriNetworkProxyLogLevel.WARNING }
            val errorCount = activeLogs.count { it.level == KiyoriNetworkProxyLogLevel.ERROR }
            val warningAndErrorCount = warningCount + errorCount
            val sourceCounts =
                activeLogs
                    .groupingBy { it.source }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
            val effectiveSourceFilter = logSourceFilter?.takeIf { source -> activeLogs.any { it.source == source } }
            val visibleLogs = projectNetworkProxyLogs(activeLogs, logSearchQuery, logFilter, effectiveSourceFilter)

            item(key = "network_proxy_logs_status") {
                NetworkProxyLogRuntimeCard(
                    config = config,
                    runtimePhase = runtimeState.phase,
                    mixedPort = runtimeState.mixedPort,
                    runtimeGeneration = runtimeState.runtimeGeneration,
                    activeSubscription = activeSubscription,
                    selectedNodeName = activeProxySelection?.selectedItemName,
                    externalRouteState = externalRouteState,
                    totalCount = activeLogs.size,
                    infoCount = infoCount,
                    warningCount = warningCount,
                    errorCount = errorCount,
                    droppedCount = droppedLogCount.toInt(),
                    paused = logStreamPaused,
                    bufferedDelta = bufferedDelta,
                    activeFilter = logFilter,
                    onSelectFilter = { logFilter = it },
                    onResumeStream = {
                        logStreamPaused = false
                        pausedLogSnapshot = emptyList()
                    },
                )
            }

            item(key = "network_proxy_logs_controls") {
                KiyoriSettingsGroupSection(
                    title = "筛选与搜索",
                    description =
                        "显示 ${visibleLogs.size}/${activeLogs.size} 条（最新在前）。顶部复制和导出始终包含全部 ${proxyLogs.size} 条保留记录（按发生正序，不受筛选影响）；凭据、订阅地址和私有路径已自动脱敏。",
                ) {
                    KiyoriSearchField(
                        value = logSearchQuery,
                        onValueChange = { logSearchQuery = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        singleLine = true,
                        label = { Text("搜索代理日志") },
                        placeholder = { Text("时间、级别、来源、域名或错误类型") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (logSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { logSearchQuery = "" }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "清除搜索")
                                }
                            }
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        NetworkProxyLogFilter.entries.forEach { filter ->
                            val count = when (filter) {
                                NetworkProxyLogFilter.ALL -> activeLogs.size
                                NetworkProxyLogFilter.WARNING_AND_ERROR -> warningAndErrorCount
                                NetworkProxyLogFilter.ERROR -> errorCount
                            }
                            FilterChip(
                                selected = logFilter == filter,
                                onClick = { logFilter = filter },
                                label = { Text("${filter.label} ($count)") },
                            )
                        }
                    }
                    if (sourceCounts.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 16.dp, top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = effectiveSourceFilter == null,
                                onClick = { logSourceFilter = null },
                                label = { Text("全部来源") },
                            )
                            sourceCounts.forEach { (source, count) ->
                                FilterChip(
                                    selected = effectiveSourceFilter == source,
                                    onClick = {
                                        logSourceFilter = if (effectiveSourceFilter == source) null else source
                                    },
                                    label = { Text("$source ($count)") },
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = activeOperation == null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            onClick = {
                                if (logStreamPaused) {
                                    logStreamPaused = false
                                    pausedLogSnapshot = emptyList()
                                } else {
                                    pausedLogSnapshot = proxyLogs
                                    logStreamPaused = true
                                }
                            },
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(
                                if (logStreamPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (logStreamPaused) "恢复" else "暂停", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = proxyLogs.isNotEmpty() && activeOperation == null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            onClick = {
                                pendingLogExportText = manager.exportLogText()
                                val timestamp =
                                    SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                                logExportLauncher.launch("kiyori-network-proxy-$timestamp.txt")
                            },
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("导出", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = proxyLogs.isNotEmpty() && activeOperation == null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            onClick = { clearLogDialogVisible = true },
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (proxyLogs.isNotEmpty()) MaterialTheme.colorScheme.error else LocalKiyoriSettingsColors.current.secondaryText,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "清空",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (proxyLogs.isNotEmpty()) MaterialTheme.colorScheme.error else LocalKiyoriSettingsColors.current.secondaryText,
                            )
                        }
                    }
                    NetworkProxyOperationFeedback(
                        NetworkProxyOperationArea.LOGS,
                        activeOperation,
                        feedback,
                        false,
                    )
                }
            }

            if (activeLogs.isEmpty()) {
                item(key = "network_proxy_logs_empty") {
                    KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp),
                            )
                            Text(
                                text = "暂无代理日志",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = LocalKiyoriSettingsColors.current.primaryText,
                            )
                            Text(
                                text = "导入或启用代理、切换节点、节点测速，或在图片生成、阅读与浏览器中发起网络请求后，诊断记录会实时出现在这里。",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                            )
                        }
                    }
                }
            } else if (visibleLogs.isEmpty()) {
                item(key = "network_proxy_logs_no_match") {
                    KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Outlined.FilterAltOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp),
                            )
                            Text(
                                text = "没有匹配的日志记录",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = LocalKiyoriSettingsColors.current.primaryText,
                            )
                            Text(
                                text = "可清除搜索关键词或重置级别与来源筛选条件。",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                            )
                            FilledTonalButton(
                                onClick = {
                                    logSearchQuery = ""
                                    logFilter = NetworkProxyLogFilter.ALL
                                    logSourceFilter = null
                                },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("重置筛选")
                            }
                        }
                    }
                }
            } else {
                items(items = visibleLogs, key = { it.id }) { entry ->
                    NetworkProxyLogEntryCard(
                        entry = entry,
                        onClick = { selectedLogEntry = entry },
                        onCopy = {
                            context.copyPlainTextToClipboard("Kiyori 代理日志", networkProxyLogDetailText(entry))
                            feedback = NetworkProxyFeedback(NetworkProxyOperationArea.LOGS, "已复制单条日志。", isError = false)
                        },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }

        if (pageSection == NetworkProxyPageSection.CURRENT_NODE) {
            val subscription = sectionSubscription
            val group = selectedGroupTab
            val runtimeMatches = subscription != null && runtimeState.subscriptionId == subscription.id
            val runtimeGroups = runtimeState.groups.takeIf { runtimeMatches }.orEmpty()
            val liveGroup = group?.let { target -> runtimeGroups.firstOrNull { it.name == target.name } }
            val currentItem =
                if (subscription != null && group != null) {
                    liveGroup?.currentItem ?: subscription.selectedGroupItems[group.name]
                } else {
                    null
                }
            val allNodes =
                if (subscription != null && group != null) {
                    displayGroupNodes(subscription, group, runtimeState.nodes.takeIf { runtimeMatches }.orEmpty())
                } else {
                    emptyList()
                }
            val query = nodeSearchQuery.trim().lowercase(Locale.ROOT)
            val filteredNodes = allNodes.filter { node ->
                query.isBlank() || node.name.lowercase(Locale.ROOT).contains(query) || node.type.lowercase(Locale.ROOT).contains(query)
            }
            val displayedNodes = sortNetworkProxyNodes(filteredNodes, nodeSort)
            val testedCount = allNodes.count { it.status == MihomoNodeTestStatus.SUCCESS && it.delayMillis != null }

            item(key = "network_proxy_current_node_header") {
                KiyoriSettingsGroupSection(
                    title = subscription?.displayName ?: NETWORK_PROXY_NODE_SELECTION_TITLE,
                    description = subscription?.let { "${subscriptionSourceLabel(it)} · ${subscriptionDescription(it)}" }
                        ?: "请先在订阅管理中导入并切换一份 Clash / Mihomo 订阅。",
                ) {
                    if (subscription == null) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "当前没有可用订阅，请先导入 Clash / Mihomo 订阅后再选择节点。",
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            FilledTonalButton(
                                onClick = { pageSection = NetworkProxyPageSection.SUBSCRIPTIONS },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("前往订阅管理")
                            }
                        }
                    } else {
                        KiyoriSearchField(
                            value = nodeSearchQuery,
                            onValueChange = { nodeSearchQuery = it },
                            singleLine = true,
                            enabled = controlsEnabled,
                            placeholder = { Text("搜索当前分组节点或协议类型") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = if (nodeSearchQuery.isBlank()) null else {
                                { IconButton(onClick = { nodeSearchQuery = "" }) { Icon(Icons.Outlined.Clear, contentDescription = "清除搜索") } }
                            },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        NetworkProxyGroupTabs(
                            groups = sectionGroups,
                            selectedGroupName = selectedGroupTab?.name,
                            enabled = controlsEnabled,
                            onSelect = { nextGroup ->
                                selectedGroupTabName = nextGroup.name
                                nodeSearchQuery = ""
                            },
                        )
                        if (group != null) {
                            Text(
                                text = buildString {
                                    append(groupDisplayName(group.name))
                                    append(" · ")
                                    append(groupDescription(group, liveGroup))
                                    append(" · 可用 ")
                                    append(testedCount)
                                    append("/")
                                    append(allNodes.size)
                                    if (nodeSort != NetworkProxyNodeSort.DEFAULT) {
                                        append(" · 按${nodeSort.label}排序")
                                    }
                                    append(" · 当前：")
                                    append(currentItem ?: "未选择")
                                },
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    NetworkProxyOperationFeedback(NetworkProxyOperationArea.GROUPS, activeOperation, feedback, probeState.phase == KiyoriMihomoProbePhase.ERROR)
                }
            }

            if (subscription != null && group != null) {
                when {
                    allNodes.isEmpty() -> item(key = "network_proxy_nodes_empty") {
                        KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                "当前分组没有可显示的节点。",
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(18.dp),
                            )
                        }
                    }
                    displayedNodes.isEmpty() -> item(key = "network_proxy_nodes_no_match") {
                        KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "没有匹配当前搜索条件的节点。",
                                    color = LocalKiyoriSettingsColors.current.secondaryText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { nodeSearchQuery = "" }) { Text("清除搜索") }
                            }
                        }
                    }
                    else -> itemsIndexed(
                        items = displayedNodes,
                        key = { _, node -> "${subscription.id}:${group.name}:${node.name}" },
                    ) { _, node ->
                        NetworkProxyNodeCard(
                            node = node,
                            selected = node.name == currentItem,
                            selectable = group.manuallySelectable,
                            enabled = controlsEnabled,
                            onSelect = {
                                runOperation(
                                    NetworkProxyOperation("select_node", NetworkProxyOperationArea.GROUPS, "正在切换：${node.name}"),
                                    "已切换到 ${node.name}。",
                                ) {
                                    manager.selectGroup(subscription.id, group.name, node.name)
                                }
                            },
                            onTest = {
                                runOperation(
                                    NetworkProxyOperation("test_node", NetworkProxyOperationArea.GROUPS, "正在测速：${node.name}"),
                                    "${node.name} 测速完成。",
                                ) {
                                    if (node.type == "策略组") {
                                        manager.testSubscriptionGroup(subscription.id, node.name)
                                    } else {
                                        manager.testSubscriptionNode(subscription.id, node.name)
                                    }
                                }
                            },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }

        if (pageSection == NetworkProxyPageSection.SUBSCRIPTIONS) {
            item(key = "network_proxy_subscriptions") {
                KiyoriSettingsGroupSection(
                    title = "订阅管理",
                    description = "保存多份 Clash / Mihomo 订阅；点击订阅行立即切换当前配置，右侧菜单管理条目。",
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = controlsEnabled,
                            onClick = { openSubscriptionEditor(SubscriptionEditor.AddUrl) },
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加订阅地址", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = controlsEnabled,
                            onClick = { yamlImportTarget = YamlImportTarget.Add; filePicker.launch(arrayOf("*/*")) },
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导入订阅文件", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                    val subscriptions = config?.subscriptions.orEmpty()
                    if (subscriptions.isEmpty()) {
                        Text("还没有订阅。支持 Clash/Mihomo YAML、Base64 和 URI 节点列表；请添加地址或导入本地文件。", color = LocalKiyoriSettingsColors.current.secondaryText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(18.dp))
                    } else {
                        subscriptions.forEachIndexed { index, subscription ->
                            if (index > 0) KiyoriSettingsDivider()
                            NetworkProxySubscriptionRow(
                                subscription = subscription,
                                active = subscription.id == config?.activeSubscriptionId,
                                enabled = controlsEnabled,
                                menuExpanded = subscriptionActionsId == subscription.id,
                                onSelect = {
                                    if (subscription.id == config?.activeSubscriptionId) {
                                        feedback = NetworkProxyFeedback(NetworkProxyOperationArea.SUBSCRIPTIONS, "${subscription.displayName} 已是当前订阅。", false)
                                    } else {
                                        runOperation(NetworkProxyOperation("switch_subscription", NetworkProxyOperationArea.SUBSCRIPTIONS, "正在切换当前订阅"), "当前订阅已切换为 ${subscription.displayName}。") {
                                            manager.switchActiveSubscription(subscription.id)
                                        }
                                    }
                                },
                                onOpenMenu = { subscriptionActionsId = subscription.id },
                                onDismissMenu = { subscriptionActionsId = null },
                                onUpdate = {
                                    subscriptionActionsId = null
                                    if (subscription.sourceType == KiyoriSubscriptionSourceType.URL) {
                                        runOperation(NetworkProxyOperation("update_subscription", NetworkProxyOperationArea.SUBSCRIPTIONS, "正在下载、校验并更新订阅"), "${subscription.displayName} 已更新。") { manager.updateUrlSubscription(subscription.id) }
                                    } else {
                                        yamlImportTarget = YamlImportTarget.Replace(subscription.id)
                                        filePicker.launch(arrayOf("*/*"))
                                    }
                                },
                                onEdit = { subscriptionActionsId = null; openSubscriptionEditor(SubscriptionEditor.Edit(subscription.id)) },
                                onCopy = {
                                    subscriptionActionsId = null
                                    runOperation(NetworkProxyOperation("duplicate_subscription", NetworkProxyOperationArea.SUBSCRIPTIONS, "正在复制订阅"), "已复制 ${subscription.displayName}。") {
                                        manager.duplicateSubscription(subscription.id, "${subscription.displayName} 副本")
                                    }
                                },
                                onDelete = { subscriptionActionsId = null; deleteSubscriptionId = subscription.id },
                            )
                        }
                    }
                    NetworkProxyOperationFeedback(NetworkProxyOperationArea.SUBSCRIPTIONS, activeOperation, feedback, false)
                }
            }
        }

        if (pageSection == NetworkProxyPageSection.RULES) {
            item(key = "network_proxy_rules_search") {
                KiyoriSettingsGroupSection(
                    title = "规则管理",
                    description = "自定义规则优先于当前订阅规则；订阅更新会覆盖订阅规则编辑，不影响自定义规则。",
                ) {
                    KiyoriSearchField(
                        value = ruleSearchQuery,
                        onValueChange = { ruleSearchQuery = it },
                        singleLine = true,
                        enabled = controlsEnabled,
                        placeholder = { Text("搜索规则类型、匹配内容或目标") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = if (ruleSearchQuery.isBlank()) null else {
                            { IconButton(onClick = { ruleSearchQuery = "" }) { Icon(Icons.Outlined.Clear, contentDescription = "清除搜索") } }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            item(key = "network_proxy_custom_rules_header") {
                KiyoriSettingsGroupSection(
                    title = "自定义规则",
                    description = "由你创建并单独加密保存，始终排在订阅规则前。",
                ) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        enabled = controlsEnabled,
                        onClick = { openCustomRuleEditor(CustomRuleEditor.Add) },
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("添加自定义规则", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                    if (filteredCustomRules(config?.customRules.orEmpty(), ruleSearchQuery).isEmpty()) {
                        Text(
                            text = if (config?.customRules.isNullOrEmpty()) "暂无自定义规则。" else "没有匹配的自定义规则。",
                            color = LocalKiyoriSettingsColors.current.secondaryText,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(18.dp),
                        )
                    }
                }
            }
            items(
                items = filteredCustomRules(config?.customRules.orEmpty(), ruleSearchQuery),
                key = KiyoriNetworkProxyRule::id,
            ) { rule ->
                KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    CustomRuleRow(
                        rule = rule,
                        enabled = controlsEnabled,
                        onEdit = { openCustomRuleEditor(CustomRuleEditor.Edit(rule.id)) },
                        onDelete = { deleteCustomRuleId = rule.id },
                        onToggle = {
                            runOperation(
                                NetworkProxyOperation("toggle_custom_rule", NetworkProxyOperationArea.ROUTING, "正在更新规则状态"),
                                "规则状态已更新。",
                            ) {
                                manager.updateCustomRule(rule.id, rule.pattern, rule.type, rule.mode, !rule.enabled)
                            }
                        },
                    )
                }
            }
            item(key = "network_proxy_subscription_rules_header") {
                KiyoriSettingsGroupSection(
                    title = "当前订阅规则",
                    description =
                        activeSubscription?.let {
                            "${it.displayName} · ${it.rules.size} 条；点击规则可编辑，更新订阅时覆盖。"
                        } ?: "尚未选择订阅。",
                ) {
                    if (filteredSubscriptionRules(activeSubscription?.rules.orEmpty(), ruleSearchQuery).isEmpty()) {
                        Text(
                            text = if (activeSubscription?.rules.isNullOrEmpty()) "当前订阅没有可执行规则。" else "没有匹配的订阅规则。",
                            color = LocalKiyoriSettingsColors.current.secondaryText,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(18.dp),
                        )
                    }
                    NetworkProxyOperationFeedback(NetworkProxyOperationArea.ROUTING, activeOperation, feedback, false)
                }
            }
            items(
                items = filteredSubscriptionRules(activeSubscription?.rules.orEmpty(), ruleSearchQuery),
                key = { indexedRule -> "${activeSubscription?.id}:${indexedRule.index}" },
            ) { indexedRule ->
                KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    SubscriptionRuleRow(
                        rule = indexedRule.value,
                        enabled = controlsEnabled,
                        onEdit = {
                            activeSubscription?.let { subscription ->
                                openSubscriptionRuleEditor(subscription.id, indexedRule.index, indexedRule.value)
                            }
                        },
                    )
                }
            }
        }

        if (pageSection == NetworkProxyPageSection.SCRIPTS) {
            val normalizedScriptQuery = scriptSearchQuery.trim().lowercase(Locale.ROOT)
            val visibleScripts =
                if (normalizedScriptQuery.isBlank()) {
                    discoveredScriptCatalog
                } else {
                    discoveredScriptCatalog.filter { script ->
                        script.displayName.lowercase(Locale.ROOT).contains(normalizedScriptQuery) ||
                            script.packageName.lowercase(Locale.ROOT).contains(normalizedScriptQuery) ||
                            script.description.lowercase(Locale.ROOT).contains(normalizedScriptQuery)
                    }
                }
            if (discoveredScriptCatalog.isEmpty()) {
                item(key = "network_proxy_scripts_empty") {
                    KiyoriSettingsGroupSection(
                        title = "脚本规则",
                        description = "只显示已安装的传统 JsEngine 脚本，启用状态不影响识别；ToolPkg 统一归入 AI 工具。",
                    ) {
                        if (scriptCatalogRefreshing && !scriptCatalogLoaded) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    "正在扫描已安装的传统脚本…",
                                    color = LocalKiyoriSettingsColors.current.secondaryText,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else {
                            Text(
                                "当前没有已安装的传统脚本。",
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(18.dp),
                            )
                        }
                    }
                }
            } else {
                if (discoveredScriptCatalog.size > 4) {
                    item(key = "network_proxy_scripts_search") {
                        KiyoriSettingsGroupSection(
                            title = "筛选脚本",
                            description = "共 ${discoveredScriptCatalog.size} 个传统脚本 · 已单独配置 ${config?.scriptModes?.size ?: 0} 个规则",
                        ) {
                            KiyoriSearchField(
                                value = scriptSearchQuery,
                                onValueChange = { scriptSearchQuery = it },
                                singleLine = true,
                                enabled = controlsEnabled,
                                placeholder = { Text("搜索脚本名称或包名") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                trailingIcon = if (scriptSearchQuery.isBlank()) null else {
                                    {
                                        IconButton(onClick = { scriptSearchQuery = "" }) {
                                            Icon(Icons.Outlined.Clear, contentDescription = "清除搜索")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                if (visibleScripts.isEmpty()) {
                    item(key = "network_proxy_scripts_no_match") {
                        KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "没有匹配的脚本。",
                                    color = LocalKiyoriSettingsColors.current.secondaryText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { scriptSearchQuery = "" }) { Text("清除搜索") }
                            }
                        }
                    }
                }
                visibleScripts
                    .groupBy(ScriptPackageCatalogEntry::categoryKey)
                    .forEach { (categoryKey, scriptsInCategory) ->
                        item(key = "network_proxy_scripts_category_$categoryKey") {
                            val categoryLabel = scriptsInCategory.first().categoryLabel
                            val categoryVisual = resolvePackageCategoryVisual(categoryLabel)
                            KiyoriSettingsGroupSection(
                                title = categoryLabel,
                                description = "${scriptsInCategory.size} 个已安装脚本；未启用脚本也可预先配置规则。",
                            ) {
                                scriptsInCategory.forEachIndexed { index, script ->
                                    if (index > 0) KiyoriSettingsDivider()
                                    val mode = config?.scriptModes?.get(script.packageName)
                                    val scriptDescription =
                                        listOfNotNull(
                                            if (script.enabled) "已启用" else "未启用",
                                            script.packageName,
                                            script.description.takeIf(String::isNotBlank),
                                        ).joinToString(" · ")
                                    KiyoriSettingsRow(
                                        title = script.displayName,
                                        description = scriptDescription,
                                        kind = KiyoriSettingsRowKind.NAVIGATION,
                                        icon = categoryVisual.icon.toImageVector(),
                                        iconTone = KiyoriSemanticTone.BLUE,
                                        value = networkProxyOverrideLabel(mode ?: KiyoriNetworkOverrideMode.INHERIT),
                                        enabled = controlsEnabled,
                                        onClick = {
                                            pendingModeSelection =
                                                ModeSelection.Script(script.packageName, script.displayName)
                                        },
                                    )
                                }
                            }
                        }
                    }
            }
            item(key = "network_proxy_scripts_feedback") {
                NetworkProxyOperationFeedback(
                    NetworkProxyOperationArea.SCRIPTS,
                    activeOperation,
                    feedback,
                    false,
                )
            }
        }
        }
    }

    pendingModeSelection?.let { selection ->
        val currentOverride =
            when (selection) {
                is ModeSelection.Script -> config?.scriptModes?.get(selection.packageName) ?: KiyoriNetworkOverrideMode.INHERIT
            }
        KiyoriSettingsSelectionSheet(
            selection =
                KiyoriSettingsSelection(
                    title = "${selection.displayName}脚本规则",
                    currentValue = networkProxyOverrideLabel(currentOverride),
                    options =
                        networkProxyModeOptions.map { option ->
                            KiyoriSettingsSelectionOption(
                                label = option.label,
                                description =
                                    if (option.mode == KiyoriNetworkOverrideMode.INHERIT) {
                                        "移除此脚本的单独规则，跟随代理模式"
                                    } else {
                                        option.description
                                    },
                                selected = option.mode == currentOverride,
                                onSelect = {},
                            )
                        },
                ),
            onDismiss = { pendingModeSelection = null },
            onSelect = { option ->
                val selectedMode = networkProxyModeOptions.first { it.label == option.label }.mode
                runOperation(NetworkProxyOperation("script_rule", NetworkProxyOperationArea.SCRIPTS, "正在保存脚本规则"), "脚本规则已保存。") {
                    manager.updateConfig { current ->
                        current.copy(
                            scriptModes =
                                if (selectedMode == KiyoriNetworkOverrideMode.INHERIT) current.scriptModes - selection.packageName
                                else current.scriptModes + (selection.packageName to selectedMode),
                        )
                    }
                }
            },
        )
    }

    SubscriptionEditorDialog(
        editor = subscriptionEditor,
        config = config,
        name = editorName,
        url = editorUrl,
        urlVisible = editorUrlVisible,
        busy = activeOperation?.area == NetworkProxyOperationArea.SUBSCRIPTIONS,
        errorMessage = feedback?.takeIf { it.area == NetworkProxyOperationArea.SUBSCRIPTIONS && it.isError }?.message,
        onNameChange = { editorName = it },
        onUrlChange = { editorUrl = it },
        onToggleUrlVisibility = { editorUrlVisible = !editorUrlVisible },
        onDismiss = { if (activeOperation == null) subscriptionEditor = null },
        onConfirm = { editor ->
            val operation = NetworkProxyOperation("save_subscription", NetworkProxyOperationArea.SUBSCRIPTIONS, "正在下载、校验并保存订阅")
            when (editor) {
                SubscriptionEditor.AddUrl ->
                    runOperation(operation, "订阅已加入订阅库。", onSuccess = { subscriptionEditor = null }) {
                        manager.addSubscriptionUrl(editorUrl, editorName)
                    }
                is SubscriptionEditor.Edit -> {
                    val subscription = config?.subscriptions?.firstOrNull { it.id == editor.subscriptionId }
                        ?: return@SubscriptionEditorDialog
                    runOperation(operation, "${editorName.trim()} 已保存。", onSuccess = { subscriptionEditor = null }) {
                        if (subscription.sourceType == KiyoriSubscriptionSourceType.URL) {
                            manager.editUrlSubscription(subscription.id, editorName, editorUrl)
                        } else {
                            manager.renameSubscription(subscription.id, editorName)
                        }
                    }
                }
            }
        },
    )

    customRuleEditor?.let { editor ->
        val editingRule =
            (editor as? CustomRuleEditor.Edit)?.let { selected ->
                config?.customRules?.firstOrNull { it.id == selected.ruleId }
            }
        val validPattern = isCustomRuleInputValid(customRulePattern, customRuleType)
        KiyoriAlertDialog(
            onDismissRequest = { if (activeOperation == null) customRuleEditor = null },
            title = { Text(if (editor is CustomRuleEditor.Add) "添加自定义规则" else "编辑自定义规则") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KiyoriOutlinedTextField(
                        value = customRulePattern,
                        onValueChange = { customRulePattern = it },
                        label = { Text("匹配内容") },
                        placeholder = { Text(customRulePatternExample(customRuleType)) },
                        singleLine = true,
                        isError = customRulePattern.isNotBlank() && !validPattern,
                        supportingText = {
                            Text(customRuleTypeDescription(customRuleType))
                        },
                    )
                    Text("规则类型", style = MaterialTheme.typography.bodyMedium, color = LocalKiyoriSettingsColors.current.secondaryText)
                    Box {
                        OutlinedButton(
                            onClick = { customRuleTypeMenuVisible = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(customRuleTypeLabel(customRuleType), modifier = Modifier.weight(1f))
                            Icon(Icons.Outlined.MoreVert, contentDescription = "选择规则类型")
                        }
                        DropdownMenu(
                            expanded = customRuleTypeMenuVisible,
                            onDismissRequest = { customRuleTypeMenuVisible = false },
                        ) {
                            customRuleEditorTypes.forEach { type ->
                                DropdownMenuItem(
                                    text = { Text(customRuleTypeLabel(type)) },
                                    onClick = {
                                        customRuleType = type
                                        customRuleTypeMenuVisible = false
                                    },
                                    trailingIcon = {
                                        if (customRuleType == type) {
                                            Icon(Icons.Default.Check, contentDescription = "当前类型")
                                        }
                                    },
                                )
                            }
                        }
                    }
                    Text("匹配动作", style = MaterialTheme.typography.bodyMedium, color = LocalKiyoriSettingsColors.current.secondaryText)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            KiyoriNetworkRuleMode.PROXY to "走代理",
                            KiyoriNetworkRuleMode.DIRECT to "走直连",
                        ).forEach { (mode, label) ->
                            val selected = customRuleMode == mode
                            FilterChip(
                                selected = selected,
                                onClick = { customRuleMode = mode },
                                modifier = Modifier.weight(1f),
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = LocalKiyoriSettingsColors.current.accent.copy(alpha = 0.14f),
                                    selectedLabelColor = LocalKiyoriSettingsColors.current.accent,
                                    selectedLeadingIconColor = LocalKiyoriSettingsColors.current.accent,
                                ),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = validPattern && activeOperation == null,
                    onClick = {
                        val operation = NetworkProxyOperation("save_custom_rule", NetworkProxyOperationArea.ROUTING, "正在保存自定义规则")
                        runOperation(operation, "自定义规则已保存。", onSuccess = { customRuleEditor = null }) {
                            if (editingRule == null) {
                                manager.addCustomRule(customRulePattern, customRuleType, customRuleMode)
                            } else {
                                manager.updateCustomRule(editingRule.id, customRulePattern, customRuleType, customRuleMode, editingRule.enabled)
                            }
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { customRuleEditor = null }, enabled = activeOperation == null) { Text("取消") }
            },
        )
    }

    subscriptionRuleEditor?.let { editor ->
        val subscription = config?.subscriptions?.firstOrNull { it.id == editor.subscriptionId }
        val ruleStillExists = editor.ruleIndex in subscription?.rules.orEmpty().indices
        KiyoriAlertDialog(
            onDismissRequest = { if (activeOperation == null) subscriptionRuleEditor = null },
            title = { Text("编辑当前订阅规则") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${subscription?.displayName.orEmpty()} · 第 ${editor.ruleIndex + 1} 条",
                        color = LocalKiyoriSettingsColors.current.secondaryText,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    KiyoriOutlinedTextField(
                        value = subscriptionRuleText,
                        onValueChange = { subscriptionRuleText = it },
                        label = { Text("Mihomo 规则") },
                        minLines = 2,
                        maxLines = 5,
                        isError = subscriptionRuleText.isBlank() || subscriptionRuleText.any(Char::isISOControl),
                        supportingText = { Text("保存时重新校验规则类型、匹配内容、目标和依赖；更新订阅会覆盖此编辑。") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled =
                        activeOperation == null &&
                            ruleStillExists &&
                            subscriptionRuleText.isNotBlank() &&
                            subscriptionRuleText.none(Char::isISOControl),
                    onClick = {
                        runOperation(
                            NetworkProxyOperation("save_subscription_rule", NetworkProxyOperationArea.ROUTING, "正在校验并保存订阅规则"),
                            "订阅规则已保存。",
                            onSuccess = { subscriptionRuleEditor = null },
                        ) {
                            manager.updateSubscriptionRule(
                                subscriptionId = editor.subscriptionId,
                                ruleIndex = editor.ruleIndex,
                                rawRule = subscriptionRuleText,
                            )
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(
                    enabled = activeOperation == null,
                    onClick = { subscriptionRuleEditor = null },
                ) { Text("取消") }
            },
        )
    }

    deleteCustomRuleId?.let { ruleId ->
        val rule = config?.customRules?.firstOrNull { it.id == ruleId }
        KiyoriAlertDialog(
            onDismissRequest = { if (activeOperation == null) deleteCustomRuleId = null },
            title = { Text("删除自定义规则？") },
            text = { Text(rule?.pattern.orEmpty()) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "删除",
                    destructive = true,
                    busy = activeOperation?.id == "delete_custom_rule",
                    enabled = activeOperation == null,
                    onClick = {
                        runOperation(
                            NetworkProxyOperation("delete_custom_rule", NetworkProxyOperationArea.ROUTING, "正在删除自定义规则"),
                            "自定义规则已删除。",
                            onSuccess = { deleteCustomRuleId = null },
                        ) { manager.removeCustomRule(ruleId) }
                    },
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = "取消",
                    enabled = activeOperation == null,
                    onClick = { deleteCustomRuleId = null },
                )
            },
        )
    }

    deleteSubscriptionId?.let { subscriptionId ->
        val subscription = config?.subscriptions?.firstOrNull { it.id == subscriptionId }
        if (subscription == null) {
            deleteSubscriptionId = null
        } else {
            KiyoriAlertDialog(
                onDismissRequest = { if (activeOperation == null) deleteSubscriptionId = null },
                title = { Text("删除 ${subscription.displayName}？") },
                text = { Text("将删除该订阅的加密 YAML、策略选择和测速记录。正在使用时必须先切换或关闭代理。") },
                confirmButton = {
                    KiyoriDialogConfirmButton(
                        text = "删除",
                        destructive = true,
                        busy = activeOperation?.id == "delete_subscription",
                        enabled = activeOperation == null,
                        onClick = {
                            deleteSubscriptionId = null
                            runOperation(NetworkProxyOperation("delete_subscription", NetworkProxyOperationArea.SUBSCRIPTIONS, "正在删除订阅"), "订阅已删除。") {
                                manager.removeSubscription(subscription.id)
                            }
                        },
                    )
                },
                dismissButton = {
                    KiyoriDialogDismissButton(
                        text = "取消",
                        enabled = activeOperation == null,
                        onClick = { deleteSubscriptionId = null },
                    )
                },
            )
        }
    }

    if (resetDialogVisible) {
        KiyoriAlertDialog(
            onDismissRequest = { if (activeOperation == null) resetDialogVisible = false },
            title = { Text("重置网络代理？") },
            text = { Text("这会停止内嵌 Mihomo，并删除全部订阅、脚本规则、自定义规则和加密代理配置。") },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "重置",
                    destructive = true,
                    busy = activeOperation?.id == "reset",
                    enabled = activeOperation == null,
                    onClick = {
                        runOperation(NetworkProxyOperation("reset", NetworkProxyOperationArea.ADVANCED, "正在重置网络代理"), "网络代理设置已重置。", onSuccess = { resetDialogVisible = false }) {
                            manager.reset()
                        }
                    },
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = "取消",
                    enabled = activeOperation == null,
                    onClick = { resetDialogVisible = false },
                )
            },
        )
    }

    if (clearLogDialogVisible) {
        KiyoriAlertDialog(
            onDismissRequest = { clearLogDialogVisible = false },
            title = { Text("清空代理日志？") },
            text = { Text("这会删除当前进程内的全部代理日志，不会修改订阅、节点或连接模式。") },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "清空",
                    destructive = true,
                    onClick = {
                        manager.clearLog()
                        pausedLogSnapshot = emptyList()
                        logStreamPaused = false
                        clearLogDialogVisible = false
                        feedback =
                            NetworkProxyFeedback(
                                NetworkProxyOperationArea.LOGS,
                                "代理日志已清空。",
                                isError = false,
                            )
                    },
                )
            },
            dismissButton = {
                KiyoriDialogDismissButton(
                    text = "取消",
                    onClick = { clearLogDialogVisible = false },
                )
            },
        )
    }

    selectedLogEntry?.let { entry ->
        KiyoriDetailDialog(
            title = "${proxyLogLevelLabel(entry.level)} · ${entry.source}",
            detail = networkProxyLogDetailText(entry),
            onDismiss = { selectedLogEntry = null },
            monospace = true,
            copyLabel = "Kiyori 代理日志",
        )
    }
}

@Composable
private fun SubscriptionEditorDialog(
    editor: SubscriptionEditor?,
    config: KiyoriNetworkProxyConfig?,
    name: String,
    url: String,
    urlVisible: Boolean,
    busy: Boolean,
    errorMessage: String?,
    onNameChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onToggleUrlVisibility: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (SubscriptionEditor) -> Unit,
) {
    editor ?: return
    val existing =
        (editor as? SubscriptionEditor.Edit)?.let { target ->
            config?.subscriptions?.firstOrNull { it.id == target.subscriptionId }
        }
    val requiresUrl = editor is SubscriptionEditor.AddUrl || existing?.sourceType == KiyoriSubscriptionSourceType.URL
    val nameValid = name.isBlank() || name.trim().length <= KiyoriNetworkProxyConfig.MAX_SUBSCRIPTION_NAME_LENGTH
    val urlValid = !requiresUrl || url.trim().startsWith("https://")
    KiyoriAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(
                when {
                    editor is SubscriptionEditor.AddUrl -> "添加订阅地址"
                    requiresUrl -> "编辑订阅"
                    else -> "重命名订阅"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriOutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    singleLine = true,
                    enabled = !busy,
                    label = { Text(if (editor is SubscriptionEditor.AddUrl) "名称（可选）" else "名称") },
                    isError = !nameValid,
                    supportingText = if (!nameValid) ({ Text("名称不能超过 ${KiyoriNetworkProxyConfig.MAX_SUBSCRIPTION_NAME_LENGTH} 个字符") }) else null,
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )
                if (requiresUrl) {
                    KiyoriOutlinedTextField(
                        value = url,
                        onValueChange = onUrlChange,
                        singleLine = true,
                        enabled = !busy,
                        label = { Text("HTTPS 订阅 URL") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        visualTransformation = if (urlVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(enabled = !busy, onClick = onToggleUrlVisibility) {
                                Icon(
                                    if (urlVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (urlVisible) "隐藏订阅地址" else "显示订阅地址",
                                )
                            }
                        },
                        isError = url.isNotBlank() && !urlValid,
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在下载、清洗、校验并加密保存", style = MaterialTheme.typography.bodySmall)
                    }
                }
                errorMessage?.let { message ->
                    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(enabled = !busy && nameValid && urlValid, onClick = { onConfirm(editor) }) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(if (editor is SubscriptionEditor.AddUrl) "导入" else "保存")
                }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun NetworkProxyOperationFeedback(
    area: NetworkProxyOperationArea,
    operation: NetworkProxyOperation?,
    feedback: NetworkProxyFeedback?,
    runtimeError: Boolean,
) {
    val active = operation?.takeIf { it.area == area }
    val result = feedback?.takeIf { it.area == area }
    if (active == null && result == null && !runtimeError) return
    HorizontalDivider(color = LocalKiyoriSettingsColors.current.divider)
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            active != null -> CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
            result?.isError == true || runtimeError -> Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            else -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = LocalKiyoriSettingsColors.current.accent)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = active?.label ?: result?.message ?: "Mihomo 运行异常，请检查当前订阅与 VPN 设置。",
            color = if (result?.isError == true || runtimeError) MaterialTheme.colorScheme.error else LocalKiyoriSettingsColors.current.secondaryText,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

internal data class KiyoriActiveProxySelection(
    val chain: List<String>,
    val finalGroupName: String?,
    val selectedItemName: String?,
)

/**
 * Projects Mihomo's nested group selections into the one route the user actually cares about.
 * The root group can select another group, so showing only its `now` value is insufficient: the
 * terminal node must be resolved through the group graph and cycles must remain visible as an
 * unresolved route instead of being presented as a fabricated node.
 */
internal fun resolveActiveProxySelection(
    subscription: KiyoriProxySubscription,
    runtimeGroups: List<MihomoRuntimeGroupState>,
): KiyoriActiveProxySelection {
    val groups = subscriptionGroups(subscription).associateBy(MihomoProxyGroupSummary::name)
    val runtimeByName = runtimeGroups.associateBy(MihomoRuntimeGroupState::name)
    val chain = mutableListOf<String>()
    val visited = mutableSetOf<String>()
    var groupName: String? = MihomoConfigSanitizer.ROUTE_GROUP_NAME

    while (groupName != null) {
        if (!visited.add(groupName)) {
            return KiyoriActiveProxySelection(
                chain = chain + "循环引用",
                finalGroupName = null,
                selectedItemName = null,
            )
        }
        val group = groups[groupName] ?: break
        chain += groupDisplayName(group.name)
        val selectedItem =
            runtimeByName[group.name]?.currentItem?.takeIf(String::isNotBlank)
                ?: subscription.selectedGroupItems[group.name]?.takeIf(String::isNotBlank)
        if (selectedItem == null) {
            return KiyoriActiveProxySelection(
                chain = chain,
                finalGroupName = group.name,
                selectedItemName = null,
            )
        }
        val selectedGroup = groups[selectedItem]
        if (selectedGroup == null) {
            return KiyoriActiveProxySelection(
                chain = chain + selectedItem,
                finalGroupName = group.name,
                selectedItemName = selectedItem,
            )
        }
        groupName = selectedGroup.name
    }
    return KiyoriActiveProxySelection(
        chain = chain,
        finalGroupName = null,
        selectedItemName = null,
    )
}

private fun subscriptionGroups(subscription: KiyoriProxySubscription): List<MihomoProxyGroupSummary> =
    (listOf(rootGroupSummary(subscription)) + subscription.summary.groups)
        .distinctBy(MihomoProxyGroupSummary::name)

private fun rootGroupSummary(subscription: KiyoriProxySubscription): MihomoProxyGroupSummary =
    MihomoProxyGroupSummary(
        name = MihomoConfigSanitizer.ROUTE_GROUP_NAME,
        type = "select",
        options = subscription.summary.rootCandidates,
        providerNames = subscription.summary.providerNames.takeIf { subscription.summary.rootCandidates.isEmpty() }.orEmpty(),
        manuallySelectable = true,
    )

private fun displayNodes(
    subscription: KiyoriProxySubscription,
    runtimeNodes: List<MihomoRuntimeNodeState>,
): List<MihomoNodeTestResult> {
    val stored = subscription.nodeTests.associateBy(MihomoNodeTestResult::name).toMutableMap()
    subscription.summary.staticProxies.forEach { proxy ->
        stored.putIfAbsent(
            proxy.name,
            MihomoNodeTestResult(
                name = proxy.name,
                type = proxy.type,
                groupNames =
                    subscriptionGroups(subscription)
                        .filter { group -> proxy.name in group.options }
                        .map(MihomoProxyGroupSummary::name),
            ),
        )
    }
    runtimeNodes.forEach { node ->
        val previous = stored[node.name]
        stored[node.name] =
            MihomoNodeTestResult(
                name = node.name,
                type = node.type,
                groupNames = node.groupNames,
                delayMillis = node.delayMillis ?: previous?.delayMillis,
                status = if (node.delayMillis != null) MihomoNodeTestStatus.SUCCESS else previous?.status ?: MihomoNodeTestStatus.UNTESTED,
                testedAtEpochMillis = previous?.testedAtEpochMillis ?: 0L,
            )
    }
    return stored.values.toList()
}

private fun displayGroupNodes(
    subscription: KiyoriProxySubscription,
    group: MihomoProxyGroupSummary,
    runtimeNodes: List<MihomoRuntimeNodeState>,
): List<MihomoNodeTestResult> {
    val knownGroups = subscriptionGroups(subscription).associateBy(MihomoProxyGroupSummary::name)
    val nodes =
        displayNodes(subscription, runtimeNodes)
            .filter { node -> group.name in node.groupNames }
            .associateBy(MihomoNodeTestResult::name)
            .toMutableMap()
    group.options.forEach { option ->
        if (option !in nodes) {
            nodes[option] =
                MihomoNodeTestResult(
                    name = option,
                    type = if (option in knownGroups) "策略组" else "节点",
                    groupNames = listOf(group.name),
                )
        }
    }
    return nodes.values.toList()
}

/**
 * Applies the node-page order without changing the source order used by the default view.
 * Delay sorting deliberately puts every non-success result after measured nodes so an old or
 * missing delay can never look faster than an actual measurement.
 */
internal fun sortNetworkProxyNodes(
    nodes: List<MihomoNodeTestResult>,
    sort: NetworkProxyNodeSort,
): List<MihomoNodeTestResult> {
    if (sort == NetworkProxyNodeSort.DEFAULT) return nodes
    return nodes.withIndex()
        .sortedWith(
            Comparator { left, right ->
                when (sort) {
                    NetworkProxyNodeSort.NAME ->
                        compareValuesBy(
                            left,
                            right,
                            { it.value.name.lowercase(Locale.ROOT) },
                            { it.value.name },
                            { it.index },
                        )
                    NetworkProxyNodeSort.DELAY ->
                        compareValuesBy(
                            left,
                            right,
                            { indexed ->
                                if (indexed.value.status == MihomoNodeTestStatus.SUCCESS && indexed.value.delayMillis != null) 0 else 1
                            },
                            { indexed -> indexed.value.delayMillis ?: Int.MAX_VALUE },
                            { indexed -> indexed.value.name.lowercase(Locale.ROOT) },
                            { it.index },
                        )
                    NetworkProxyNodeSort.DEFAULT -> left.index.compareTo(right.index)
                }
            },
        )
        .map(IndexedValue<MihomoNodeTestResult>::value)
}

private fun subscriptionDescription(subscription: KiyoriProxySubscription): String =
    buildList {
        add(subscription.summary.inputFormat)
        add("${subscription.summary.proxyCount} 节点")
        add("${subscription.summary.groupCount} 策略组")
        if (subscription.summary.isolatedProxyCount > 0) add("${subscription.summary.isolatedProxyCount} 隔离")
        if (subscription.summary.rejectedProxyCount > 0) add("${subscription.summary.rejectedProxyCount} 拒绝")
        if (subscription.summary.unsupportedProxyCount > 0) add("${subscription.summary.unsupportedProxyCount} 不支持")
    }.joinToString(" · ")

private fun subscriptionListDescription(subscription: KiyoriProxySubscription): String {
    val source = subscriptionSourceLabel(subscription)
    val usage = subscription.usage
    val remaining =
        if (usage?.totalBytes != null && usage.downloadBytes != null && usage.uploadBytes != null) {
            (usage.totalBytes - usage.downloadBytes - usage.uploadBytes).coerceAtLeast(0L)
        } else {
            null
        }
    return buildString {
        append(source)
        append(" · ")
        append(subscriptionDescription(subscription))
        remaining?.let { append(" · 剩余 ${formatSubscriptionBytes(it)}") }
    }
}

private fun subscriptionSourceLabel(subscription: KiyoriProxySubscription): String =
    when (subscription.sourceType) {
        KiyoriSubscriptionSourceType.URL -> maskedSubscriptionHost(subscription.subscriptionUrl)
        KiyoriSubscriptionSourceType.LOCAL_FILE -> subscription.sourceLabel.ifBlank { "本地 YAML" }
    }

private fun nodeInventoryDescription(
    subscription: KiyoriProxySubscription,
    runtimeNodes: List<MihomoRuntimeNodeState>,
): String {
    val nodes = displayNodes(subscription, runtimeNodes)
    val tested = nodes.count { it.status != MihomoNodeTestStatus.UNTESTED }
    return "${nodes.size} 个节点 · $tested 个有测速记录"
}

private fun nodeDescription(node: MihomoNodeTestResult): String {
    val status =
        when (node.status) {
            MihomoNodeTestStatus.UNTESTED -> "未测速"
            MihomoNodeTestStatus.SUCCESS -> node.delayMillis?.let { "${it} ms" } ?: "成功"
            MihomoNodeTestStatus.TIMEOUT -> "超时"
            MihomoNodeTestStatus.FAILED -> "失败"
        }
    val groups = node.groupNames.joinToString("、").ifBlank { "未分组" }
    return "${node.type} · $status · $groups"
}

private fun nodeDelayLabel(node: MihomoNodeTestResult): String =
    when (node.status) {
        MihomoNodeTestStatus.UNTESTED -> "未测速"
        MihomoNodeTestStatus.SUCCESS -> node.delayMillis?.let { "${it} ms" } ?: "成功"
        MihomoNodeTestStatus.TIMEOUT -> "超时"
        MihomoNodeTestStatus.FAILED -> "失败"
    }

private fun groupDescription(
    group: MihomoProxyGroupSummary,
    runtime: MihomoRuntimeGroupState?,
): String {
    val count = runtime?.allItems?.size ?: group.options.size
    return if (group.manuallySelectable) "手动选择 · $count 个项目" else "${group.type} · $count 个项目"
}

private fun groupDisplayName(name: String): String =
    if (name == MihomoConfigSanitizer.ROUTE_GROUP_NAME) "默认代理" else name

private fun networkProxyOverrideLabel(mode: KiyoriNetworkOverrideMode): String =
    when (mode) {
        KiyoriNetworkOverrideMode.INHERIT -> "跟随模式"
        KiyoriNetworkOverrideMode.DIRECT -> "直连"
        KiyoriNetworkOverrideMode.PROXY -> "代理"
    }

private fun networkProxyRuntimeDescription(
    config: KiyoriNetworkProxyConfig?,
    phase: KiyoriMihomoRuntimePhase,
    activeSubscription: KiyoriProxySubscription?,
    externalRouteState: KiyoriExternalNetworkRouteState,
): String =
    when {
        config == null -> "加密配置不可读取，可在本页重置"
        !KiyoriNetworkProxyPolicy.canEnable(config) -> "请先导入并选择有效订阅，才能启用应用内代理"
        !config.enabled -> "已关闭；Kiyori 使用 Android 系统网络与系统代理"
        !KiyoriNetworkProxyPolicy.hasConfiguredProxyRoute(config) -> "已开启；Kiyori 代理模块均直连，仍遵循 Android 系统路由"
        externalRouteState.isActiveForApp ->
            "已开启；${externalSystemRouteLabel(externalRouteState)}接管中，外部路由关闭后自动恢复内嵌代理"
        activeSubscription == null -> "已开启；需要选择当前订阅"
        phase == KiyoriMihomoRuntimePhase.RUNNING -> "运行中 · ${networkProxyConnectionModeLabel(config.defaultMode)} · ${activeSubscription.displayName}"
        phase == KiyoriMihomoRuntimePhase.STARTING -> "正在启动 ${activeSubscription.displayName}"
        phase == KiyoriMihomoRuntimePhase.STOPPING -> "正在停止内嵌 Mihomo"
        phase == KiyoriMihomoRuntimePhase.ERROR -> "运行失败；设置仍保留"
        else -> "已开启；等待代理模块发起请求"
    }

private fun externalSystemRouteLabel(state: KiyoriExternalNetworkRouteState): String =
    when {
        state.appDefaultNetworkUsesVpn && state.systemHttpProxyConfigured -> "系统 VPN 与 HTTP/PAC 代理"
        state.appDefaultNetworkUsesVpn -> "系统 VPN"
        state.systemHttpProxyConfigured -> "Android HTTP/PAC 代理"
        else -> "Android 系统网络"
    }

private fun networkProxyConnectionModeLabel(mode: KiyoriNetworkConnectionMode): String =
    when (mode) {
        KiyoriNetworkConnectionMode.RULE -> "规则"
        KiyoriNetworkConnectionMode.GLOBAL,
        KiyoriNetworkConnectionMode.PROXY,
        -> "全局"
        KiyoriNetworkConnectionMode.DIRECT -> "直连"
    }

internal enum class NetworkProxyLogFilter(val label: String) {
    ALL("全部"),
    WARNING_AND_ERROR("警告与错误"),
    ERROR("仅错误"),
}

internal fun projectNetworkProxyLogs(
    entries: List<KiyoriNetworkProxyLogEntry>,
    query: String,
    filter: NetworkProxyLogFilter,
    sourceFilter: String? = null,
): List<KiyoriNetworkProxyLogEntry> {
    val text = query.trim()
    val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
    // 使用插入顺序，系统时间回拨不会打乱诊断顺序；导出仍保留原始正序。
    return entries.asReversed().filter { entry ->
        val acceptsLevel = when (filter) {
            NetworkProxyLogFilter.ALL -> true
            NetworkProxyLogFilter.WARNING_AND_ERROR -> entry.level != KiyoriNetworkProxyLogLevel.INFO
            NetworkProxyLogFilter.ERROR -> entry.level == KiyoriNetworkProxyLogLevel.ERROR
        }
        val acceptsSource = sourceFilter.isNullOrBlank() || entry.source == sourceFilter
        acceptsLevel && acceptsSource && (text.isEmpty() ||
            entry.source.contains(text, ignoreCase = true) ||
            entry.message.contains(text, ignoreCase = true) ||
            entry.level.name.contains(text, ignoreCase = true) ||
            networkProxyLogDisplayText(entry, timeFormat).contains(text, ignoreCase = true) ||
            java.time.Instant.ofEpochMilli(entry.timestampEpochMillis).toString().contains(text, ignoreCase = true) ||
            java.time.Instant.ofEpochMilli(entry.lastTimestampEpochMillis).toString().contains(text, ignoreCase = true))
    }
}

private fun networkProxyLogDetailText(entry: KiyoriNetworkProxyLogEntry): String {
    val localFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
    return buildString {
        appendLine("级别：${proxyLogLevelLabel(entry.level)} (${entry.level.name})")
        appendLine("来源：${entry.source}")
        appendLine("首次时间：${localFormat.format(Date(entry.timestampEpochMillis))}")
        appendLine("UTC 时间：${java.time.Instant.ofEpochMilli(entry.timestampEpochMillis)}")
        if (entry.repeatCount > 1) {
            appendLine("重复次数：${entry.repeatCount} 次（末次 ${localFormat.format(Date(entry.lastTimestampEpochMillis))}）")
        }
        appendLine()
        append(entry.message)
    }
}

@Composable
private fun NetworkProxyLogRuntimeCard(
    config: KiyoriNetworkProxyConfig?,
    runtimePhase: KiyoriMihomoRuntimePhase,
    mixedPort: Int?,
    runtimeGeneration: Long?,
    activeSubscription: KiyoriProxySubscription?,
    selectedNodeName: String?,
    externalRouteState: KiyoriExternalNetworkRouteState,
    totalCount: Int,
    infoCount: Int,
    warningCount: Int,
    errorCount: Int,
    droppedCount: Int,
    paused: Boolean,
    bufferedDelta: Int,
    activeFilter: NetworkProxyLogFilter,
    onSelectFilter: (NetworkProxyLogFilter) -> Unit,
    onResumeStream: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val (statusLabel, statusTint) = when {
        externalRouteState.isActiveForApp -> "${externalSystemRouteLabel(externalRouteState)}接管" to MaterialTheme.colorScheme.tertiary
        config?.enabled != true -> "代理未启用" to colors.secondaryText
        runtimePhase == KiyoriMihomoRuntimePhase.RUNNING -> "Mihomo 运行中" to MaterialTheme.colorScheme.primary
        runtimePhase == KiyoriMihomoRuntimePhase.STARTING -> "正在启动" to MaterialTheme.colorScheme.tertiary
        runtimePhase == KiyoriMihomoRuntimePhase.ERROR -> "运行异常" to MaterialTheme.colorScheme.error
        else -> "待命" to colors.secondaryText
    }
    KiyoriSettingsGroupCard(modifier = Modifier.padding(horizontal = 16.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(9.dp).background(statusTint, CircleShape))
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                    modifier = Modifier.weight(1f),
                )
                config?.let {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = networkProxyConnectionModeLabel(it.defaultMode),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                if (runtimePhase == KiyoriMihomoRuntimePhase.RUNNING && mixedPort != null) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "127.0.0.1:$mixedPort",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            val detailLine = buildList {
                activeSubscription?.let { add("订阅：${it.displayName}") }
                selectedNodeName?.let { add("节点：$it") }
                runtimeGeneration?.let { add("代际 #$it") }
                if (droppedCount > 0) add("已淘汰 $droppedCount 条")
            }.joinToString(" · ")
            if (detailLine.isNotBlank()) {
                Text(
                    text = detailLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProxyLogStatTile(
                    label = "保留",
                    value = "$totalCount",
                    accent = colors.primaryText,
                    selected = activeFilter == NetworkProxyLogFilter.ALL,
                    onClick = { onSelectFilter(NetworkProxyLogFilter.ALL) },
                    modifier = Modifier.weight(1f),
                )
                ProxyLogStatTile(
                    label = "信息",
                    value = "$infoCount",
                    accent = MaterialTheme.colorScheme.primary,
                    selected = false,
                    onClick = { onSelectFilter(NetworkProxyLogFilter.ALL) },
                    modifier = Modifier.weight(1f),
                )
                ProxyLogStatTile(
                    label = "警告",
                    value = "$warningCount",
                    accent = MaterialTheme.colorScheme.tertiary,
                    selected = activeFilter == NetworkProxyLogFilter.WARNING_AND_ERROR,
                    onClick = { onSelectFilter(NetworkProxyLogFilter.WARNING_AND_ERROR) },
                    modifier = Modifier.weight(1f),
                )
                ProxyLogStatTile(
                    label = "错误",
                    value = "$errorCount",
                    accent = MaterialTheme.colorScheme.error,
                    selected = activeFilter == NetworkProxyLogFilter.ERROR,
                    onClick = { onSelectFilter(NetworkProxyLogFilter.ERROR) },
                    modifier = Modifier.weight(1f),
                )
            }
            if (paused) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (bufferedDelta > 0) "实时刷新已暂停（新增 +$bufferedDelta 条）" else "实时刷新已暂停",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onResumeStream) {
                            Text("恢复实时")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProxyLogStatTile(
    label: String,
    value: String,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = LocalKiyoriSettingsColors.current.secondaryText,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NetworkProxyLogEntryCard(
    entry: KiyoriNetworkProxyLogEntry,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val timeText = remember(entry.timestampEpochMillis) {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(entry.timestampEpochMillis))
    }
    val (accentColor, badgeContainer, badgeContent, levelIcon) = when (entry.level) {
        KiyoriNetworkProxyLogLevel.ERROR -> Quadruple(
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Outlined.ErrorOutline,
        )
        KiyoriNetworkProxyLogLevel.WARNING -> Quadruple(
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Outlined.WarningAmber,
        )
        KiyoriNetworkProxyLogLevel.INFO -> Quadruple(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Outlined.Info,
        )
    }
    KiyoriSettingsGroupCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clickable(onClick = onClick),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(shape = KiyoriUiShapes.extraSmall, color = badgeContainer) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(levelIcon, contentDescription = null, tint = badgeContent, modifier = Modifier.size(12.dp))
                            Text(
                                text = proxyLogLevelLabel(entry.level),
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeContent,
                            )
                        }
                    }
                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            text = entry.source,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (entry.repeatCount > 1) {
                        Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                text = "×${entry.repeatCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.secondaryText,
                    )
                }
                Text(
                    text = entry.message,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.primaryText,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onCopy,
                modifier = Modifier.align(Alignment.CenterVertically).size(40.dp),
            ) {
                Icon(
                    Icons.Outlined.ContentCopy,
                    contentDescription = "复制此条日志",
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

internal fun networkProxyLogDisplayText(
    entry: KiyoriNetworkProxyLogEntry,
    timeFormat: SimpleDateFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT),
): String {
    return buildString {
        append(timeFormat.format(Date(entry.timestampEpochMillis)))
        append("  ")
        append(proxyLogLevelLabel(entry.level))
        append("  ")
        append(entry.source)
        append('\n')
        append(entry.message)
        if (entry.repeatCount > 1) {
            append("  (共 ${entry.repeatCount} 次；末次 ${timeFormat.format(Date(entry.lastTimestampEpochMillis))})")
        }
    }
}

private fun proxyLogLevelLabel(level: KiyoriNetworkProxyLogLevel): String =
    when (level) {
        KiyoriNetworkProxyLogLevel.INFO -> "信息"
        KiyoriNetworkProxyLogLevel.WARNING -> "警告"
        KiyoriNetworkProxyLogLevel.ERROR -> "错误"
    }

private fun networkProxyUserMessage(error: KiyoriNetworkException): String =
    when (error.code) {
        KiyoriNetworkErrorCode.CONFIG_MISSING -> "请先导入并选择包含有效节点或策略组的订阅。"
        KiyoriNetworkErrorCode.CONFIG_INVALID -> "Clash / Mihomo 配置未通过结构或核心校验，现有配置未被覆盖。"
        KiyoriNetworkErrorCode.SETTINGS_WRITE_FAILED -> "Android Keystore 或私有配置文件写入失败，本次设置未保存。"
        KiyoriNetworkErrorCode.SUBSCRIPTION_FORMAT -> "订阅格式未通过校验：${KiyoriNetworkProxyLogStore.redact(error.message.orEmpty())}"
        KiyoriNetworkErrorCode.SUBSCRIPTION_FAILED -> "订阅连接失败。首次导入使用系统网络，可通过系统 VPN 或已下载的订阅文件导入；更新失败不会自动改走直连。"
        KiyoriNetworkErrorCode.SUBSCRIPTION_DUPLICATE -> "该订阅地址已存在；可编辑已有条目或创建副本。"
        KiyoriNetworkErrorCode.SUBSCRIPTION_NOT_FOUND -> "订阅已不存在，请刷新订阅库。"
        KiyoriNetworkErrorCode.SUBSCRIPTION_IN_USE -> "该订阅正在被代理路线使用，请先切换订阅或关闭应用内代理。"
        KiyoriNetworkErrorCode.CORE_MISSING -> "当前 APK 未包含内嵌 Mihomo 核心。"
        KiyoriNetworkErrorCode.CORE_START_FAILED -> "内嵌 Mihomo 无法启动或 Controller 不可用。"
        KiyoriNetworkErrorCode.GROUP_SELECTION_INVALID -> "策略组或所选项目已失效，请刷新节点后重新选择。"
        KiyoriNetworkErrorCode.PROXY_CONNECT_FAILED -> "节点或策略组连接测试失败，请查看测速状态。"
        KiyoriNetworkErrorCode.HTTP_FAILED -> "当前网络请求失败。"
        KiyoriNetworkErrorCode.WEBVIEW_UNSUPPORTED -> "当前 Android System WebView 不支持应用内代理。"
    }

private fun unexpectedOperationMessage(area: NetworkProxyOperationArea): String =
    when (area) {
        NetworkProxyOperationArea.SUBSCRIPTIONS -> "订阅操作未完成，请检查文件访问权限或稍后重试。"
        NetworkProxyOperationArea.GROUPS -> "节点或策略组操作未完成。"
        else -> "网络代理操作未完成，请稍后重试。"
    }

private fun maskedSubscriptionHost(rawUrl: String): String =
    runCatching { rawUrl.toUri().host.orEmpty().ifBlank { "远端订阅" } }.getOrDefault("远端订阅")

private fun formatSubscriptionBytes(bytes: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex += 1
    }
    return "${DecimalFormat("#,##0.#").format(value)} ${units[unitIndex]}"
}

@Composable
private fun NetworkProxyNodeCard(
    node: MihomoNodeTestResult,
    selected: Boolean,
    selectable: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val latencyTone =
        when (node.status) {
            MihomoNodeTestStatus.SUCCESS -> {
                val ms = node.delayMillis
                when {
                    ms == null -> KiyoriSemanticTone.GREEN
                    ms < 150 -> KiyoriSemanticTone.GREEN
                    ms < 400 -> KiyoriSemanticTone.ORANGE
                    else -> KiyoriSemanticTone.RED
                }
            }
            MihomoNodeTestStatus.TIMEOUT,
            MihomoNodeTestStatus.FAILED,
            -> KiyoriSemanticTone.RED
            MihomoNodeTestStatus.UNTESTED -> null
        }
    val latencyColors = latencyTone?.resolveColors()
    Surface(
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.42f),
        shape = KiyoriUiShapes.card,
        color = if (selected) colors.accent.copy(alpha = 0.10f) else colors.cardBackground,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) colors.accent.copy(alpha = 0.65f) else colors.divider,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { this.selected = selected }
                .clickable(enabled = enabled && selectable, role = Role.Button) { onSelect() }
                .padding(start = 16.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "已选择节点",
                    tint = colors.accent,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = node.name,
                    color = if (selected) colors.accent else colors.primaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(node.type)
                        if (!selectable) append(" · 自动策略组由 Mihomo 决定")
                    },
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = KiyoriUiShapes.small,
                color = latencyColors?.container ?: MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = nodeDelayLabel(node),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = latencyColors?.icon ?: colors.secondaryText,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            IconButton(enabled = enabled, onClick = onTest, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Default.Speed, contentDescription = "测速 ${node.name}", tint = colors.accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun NetworkProxySubscriptionRow(
    subscription: KiyoriProxySubscription,
    active: Boolean,
    enabled: Boolean,
    menuExpanded: Boolean,
    onSelect: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onUpdate: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val activeColors = KiyoriSemanticTone.GREEN.resolveColors()
    val usage = subscription.usage
    val usedBytes =
        if (usage?.downloadBytes != null && usage.uploadBytes != null) {
            (usage.downloadBytes + usage.uploadBytes).coerceAtLeast(0L)
        } else {
            null
        }
    val totalBytes = usage?.totalBytes?.takeIf { it > 0L }
    val usageFraction =
        if (usedBytes != null && totalBytes != null) {
            (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
    Row(
        modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.42f).clickable(enabled = enabled, onClick = onSelect).padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = subscription.displayName,
                    color = colors.primaryText,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    Surface(shape = KiyoriUiShapes.small, color = activeColors.container) {
                        Text(
                            "使用中",
                            color = activeColors.icon,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = subscriptionListDescription(subscription),
                color = colors.secondaryText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (usageFraction != null && usedBytes != null && totalBytes != null) {
                LinearProgressIndicator(
                    progress = { usageFraction },
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(4.dp).clip(KiyoriUiShapes.pill),
                    color = if (usageFraction > 0.85f) MaterialTheme.colorScheme.error else colors.accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
        }
        Box {
            IconButton(enabled = enabled, onClick = onOpenMenu, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "管理 ${subscription.displayName}", tint = colors.mutedIcon)
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = onDismissMenu) {
                DropdownMenuItem(
                    text = { Text("更新订阅") },
                    leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                    onClick = onUpdate,
                )
                DropdownMenuItem(
                    text = { Text("编辑") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = onEdit,
                )
                DropdownMenuItem(
                    text = { Text("创建副本") },
                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    onClick = onCopy,
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    onClick = onDelete,
                )
            }
        }
    }
}

private fun isCustomRuleInputValid(
    raw: String,
    type: KiyoriNetworkRuleType,
): Boolean = isKiyoriNetworkRulePatternValid(raw, type)

private val customRuleEditorTypes =
    KiyoriNetworkRuleType.entries.filterNot { type ->
        type in setOf(
            KiyoriNetworkRuleType.GEOSITE,
            KiyoriNetworkRuleType.IP_ASN,
            KiyoriNetworkRuleType.GEOIP,
            KiyoriNetworkRuleType.SRC_GEOIP,
            KiyoriNetworkRuleType.SRC_IP_ASN,
            KiyoriNetworkRuleType.RULE_SET,
            KiyoriNetworkRuleType.SUB_RULE,
            KiyoriNetworkRuleType.MATCH,
        )
    }

private fun customRuleTypeLabel(type: KiyoriNetworkRuleType): String =
    when (type) {
        KiyoriNetworkRuleType.DOMAIN -> "完整域名 · DOMAIN"
        KiyoriNetworkRuleType.DOMAIN_SUFFIX -> "域名后缀 · DOMAIN-SUFFIX"
        KiyoriNetworkRuleType.DOMAIN_KEYWORD -> "域名关键字 · DOMAIN-KEYWORD"
        KiyoriNetworkRuleType.IP_CIDR -> "IPv4 网段 · IP-CIDR"
        KiyoriNetworkRuleType.IP_CIDR6 -> "IPv6 网段 · IP-CIDR6"
        KiyoriNetworkRuleType.GEOIP -> "IP 国家/地区 · GEOIP"
        else -> type.wireName
    }

private fun customRuleTypeDescription(type: KiyoriNetworkRuleType): String =
    when (type) {
        KiyoriNetworkRuleType.DOMAIN -> "仅匹配这个完整域名"
        KiyoriNetworkRuleType.DOMAIN_SUFFIX -> "匹配该域名及其所有子域名"
        KiyoriNetworkRuleType.DOMAIN_KEYWORD -> "域名中包含此关键字时命中"
        KiyoriNetworkRuleType.IP_CIDR,
        KiyoriNetworkRuleType.IP_CIDR6,
        KiyoriNetworkRuleType.SRC_IP_CIDR,
        -> "使用 CIDR 表示法，例如 203.0.113.0/24"
        KiyoriNetworkRuleType.GEOIP,
        KiyoriNetworkRuleType.SRC_GEOIP,
        -> "使用国家或地区代码，例如 CN"
        else -> "填写 ${type.wireName} 的 Mihomo 匹配内容"
    }

private fun customRulePatternExample(type: KiyoriNetworkRuleType): String =
    when (type) {
        KiyoriNetworkRuleType.DOMAIN,
        KiyoriNetworkRuleType.DOMAIN_SUFFIX,
        -> "例如 example.com"
        KiyoriNetworkRuleType.DOMAIN_KEYWORD -> "例如 bilibili"
        KiyoriNetworkRuleType.IP_CIDR -> "例如 203.0.113.0/24"
        KiyoriNetworkRuleType.IP_CIDR6 -> "例如 2001:db8::/32"
        KiyoriNetworkRuleType.GEOIP,
        KiyoriNetworkRuleType.SRC_GEOIP,
        -> "例如 CN"
        else -> "输入匹配内容"
    }

private fun filteredCustomRules(
    rules: List<KiyoriNetworkProxyRule>,
    rawQuery: String,
): List<KiyoriNetworkProxyRule> {
    val query = rawQuery.trim().lowercase(Locale.ROOT)
    if (query.isBlank()) return rules
    return rules.filter { rule ->
        rule.pattern.lowercase(Locale.ROOT).contains(query) ||
            rule.type.wireName.lowercase(Locale.ROOT).contains(query) ||
            rule.mode.name.lowercase(Locale.ROOT).contains(query) ||
            customRuleTypeLabel(rule.type).lowercase(Locale.ROOT).contains(query)
    }
}

private fun filteredSubscriptionRules(
    rules: List<String>,
    rawQuery: String,
): List<IndexedValue<String>> {
    val query = rawQuery.trim().lowercase(Locale.ROOT)
    return rules.withIndex().filter { indexed ->
        query.isBlank() || indexed.value.lowercase(Locale.ROOT).contains(query)
    }
}

@Composable
private fun CustomRuleRow(
    rule: KiyoriNetworkProxyRule,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggle: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val modeTone = when (rule.mode) {
        KiyoriNetworkRuleMode.DIRECT -> KiyoriSemanticTone.GREEN
        KiyoriNetworkRuleMode.PROXY -> KiyoriSemanticTone.CYAN
    }
    val modeColors = modeTone.resolveColors()
    Row(
        modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.42f).clickable(enabled = enabled, onClick = onEdit).padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = rule.pattern,
                color = colors.primaryText,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(shape = KiyoriUiShapes.small, color = modeColors.container) {
                    Text(
                        text = when (rule.mode) {
                            KiyoriNetworkRuleMode.DIRECT -> "直连"
                            KiyoriNetworkRuleMode.PROXY -> "代理"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = modeColors.icon,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(
                    text = customRuleTypeLabel(rule.type),
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(checked = rule.enabled, onCheckedChange = { onToggle() }, enabled = enabled)
        IconButton(enabled = enabled, onClick = onDelete, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "删除规则 ${rule.pattern}",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SubscriptionRuleRow(
    rule: String,
    enabled: Boolean,
    onEdit: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val kind = rule.substringBefore(',').trim().ifBlank { "未知类型" }
    val target = rule.substringAfterLast(',').trim().ifBlank { "未知目标" }
    val targetTone = when (target.uppercase(Locale.ROOT)) {
        "DIRECT" -> KiyoriSemanticTone.GREEN
        "REJECT", "REJECT-DROP" -> KiyoriSemanticTone.RED
        else -> KiyoriSemanticTone.BLUE
    }
    val targetColors = targetTone.resolveColors()
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.42f)
                .clickable(enabled = enabled, onClick = onEdit)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = rule,
            color = colors.primaryText,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            softWrap = true,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(
                    text = kind,
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Surface(shape = KiyoriUiShapes.small, color = targetColors.container) {
                Text(
                    text = target,
                    color = targetColors.icon,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "点击编辑",
                color = colors.secondaryText,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun NetworkProxyGroupTabs(
    groups: List<MihomoProxyGroupSummary>,
    selectedGroupName: String?,
    enabled: Boolean,
    onSelect: (MihomoProxyGroupSummary) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            groups.forEach { group ->
                val selected = group.name == selectedGroupName
                FilterChip(
                    selected = selected,
                    enabled = enabled,
                    onClick = { onSelect(group) },
                    label = {
                        Text(
                            text = groupDisplayName(group.name),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                        selectedLabelColor = colors.accent,
                    ),
                )
            }
        }
        HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
    }
}

@Composable
private fun NetworkProxySegmentedMode(
    selected: KiyoriNetworkConnectionMode,
    enabled: Boolean,
    onSelect: (KiyoriNetworkConnectionMode) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val normalizedSelected =
        if (selected == KiyoriNetworkConnectionMode.PROXY) {
            KiyoriNetworkConnectionMode.GLOBAL
        } else {
            selected
        }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        border = BorderStroke(0.5.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                KiyoriNetworkConnectionMode.RULE to "规则",
                KiyoriNetworkConnectionMode.GLOBAL to "全局",
                KiyoriNetworkConnectionMode.DIRECT to "直连",
            ).forEach { (mode, label) ->
                val isSelected = normalizedSelected == mode
                val containerBg by animateColorAsState(
                    targetValue = if (isSelected) colors.accent else Color.Transparent,
                    label = "proxyModeBg",
                )
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) colors.accentContent else colors.primaryText,
                    label = "proxyModeFg",
                )
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .clip(KiyoriUiShapes.small)
                            .background(containerBg, KiyoriUiShapes.small)
                            .clickable(enabled = enabled, role = Role.RadioButton) { onSelect(mode) }
                            .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = labelColor,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

private suspend fun readNetworkProxyYaml(
    context: android.content.Context,
    uri: Uri,
): SelectedYaml {
    val displayName =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.trim().orEmpty() else ""
            }.orEmpty()
            .ifBlank { "Local YAML" }
            .take(160)
    val input =
        context.contentResolver.openInputStream(uri)
            ?: throw KiyoriNetworkException(
                KiyoriNetworkErrorCode.CONFIG_INVALID,
                "The selected YAML file could not be opened.",
            )
    val text =
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                if (output.size() + read > MihomoConfigSanitizer.MAX_YAML_BYTES) {
                    throw KiyoriNetworkException(
                        KiyoriNetworkErrorCode.CONFIG_INVALID,
                        "The selected YAML file exceeds the 4 MiB limit.",
                    )
                }
                output.write(buffer, 0, read)
            }
            MihomoConfigSanitizer.decodeUtf8(
                output.toByteArray(),
                KiyoriNetworkErrorCode.CONFIG_INVALID,
            )
        }
    return SelectedYaml(displayName = displayName, text = text)
}

private fun writeNetworkProxyLog(
    context: android.content.Context,
    uri: Uri,
    text: String,
) {
    val stream =
        context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("The selected proxy log document cannot be opened for writing.")
    stream.bufferedWriter(Charsets.UTF_8).use { writer -> writer.write(text) }
}
