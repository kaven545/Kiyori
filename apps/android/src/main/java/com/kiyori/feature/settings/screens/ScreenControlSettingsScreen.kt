package com.kiyori.feature.settings.screens

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.getModelList
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.ui.components.settings.LocalOpenKiyoriSystemPermissions
import com.kiyori.ui.components.settings.hub.KiyoriHubRowDivider
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsSection
import com.kiyori.ui.components.settings.hub.KiyoriHubSwitchRow
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.ScreenControlFinishBehavior
import com.kiyori.data.preferences.SmallWindowSizePreset
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsChoiceChipsRow
import com.kiyori.platform.services.floating.StatusIndicatorStyle
import com.kiyori.runtime.extensions.plugins.screencontrol.NativeScreenControlPlugin
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskRecord
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStatus
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.runtime.tools.system.ShizukuAuthorizer
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AI 控屏独立设置页（对齐定稿 §4.3）：
 * - 首屏区分展示主屏接管 / 小窗接管就绪检查（只读探测，绝不启动虚拟屏或自动申请权限）；
 * - 控屏插件总开关（委托 NativeScreenControlPlugin.setEnabled 可观察串行写入）+ UI_CONTROLLER 模型识图告警；
 * - 小窗接管与状态指示器 + 截图传输（含作用域精确的局部重置，绝不触碰 Root/头像/最近应用/通知）；
 * - 控屏操作记录（只读投影 PhoneAutomationTaskLogStore）与 UI 调试器入口。
 */
@Composable
internal fun ScreenControlSettingsScreen(
    onOpenUiControllerModel: () -> Unit,
    onOpenUiDebugger: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val openSystemPermissions = LocalOpenKiyoriSystemPermissions.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val displayPrefs = remember(context) { DisplayPreferencesManager.getInstance(context.applicationContext) }
    val userPrefs = remember(context) { UserPreferencesManager.getInstance(context.applicationContext) }
    val functionalConfigManager = remember(context) { FunctionalConfigManager(context.applicationContext) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val logStore = remember(context) { PhoneAutomationTaskLogStore.getInstance(context.applicationContext) }

    val pluginEnabled by displayPrefs.enableScreenControlPlugin.collectAsState(initial = true)
    val virtualDisplayEnabled by displayPrefs.enableExperimentalVirtualDisplay.collectAsState(initial = true)
    val smallWindowPreset by displayPrefs.smallWindowSizePreset.collectAsState(initial = SmallWindowSizePreset.STANDARD)
    val finishBehavior by displayPrefs.screenControlFinishBehavior.collectAsState(initial = ScreenControlFinishBehavior.AUTO_DOCK)
    val auraGlow by displayPrefs.enableSmallWindowAuraGlow.collectAsState(initial = true)
    val bitrateKbps by displayPrefs.virtualDisplayBitrateKbps.collectAsState(initial = 3000)
    val screenshotFormat by displayPrefs.screenshotFormat.collectAsState(initial = "JPG")
    val screenshotQuality by displayPrefs.screenshotQuality.collectAsState(initial = 75)
    val screenshotScale by displayPrefs.screenshotScalePercent.collectAsState(initial = 75)
    val uiAccessibilityMode by userPrefs.uiAccessibilityMode.collectAsState(initial = false)
    val taskRecords by logStore.records.collectAsState()

    val assignments by functionalConfigManager.functionConfigMappingWithIndexFlow
        .collectAsStateWithLifecycle<Map<FunctionType, FunctionConfigMapping>?>(initialValue = null)
    val uiMapping = assignments?.get(FunctionType.UI_CONTROLLER) ?: FunctionConfigMapping()
    val uiModelState by remember(uiMapping.configId) {
        modelConfigManager.getModelConfigLoadStateFlow(uiMapping.configId)
    }.collectAsStateWithLifecycle(initialValue = null)
    val uiModelConfig = (uiModelState as? ModelConfigManager.ModelConfigLoadState.Ready)?.config
    val uiModelLabel = remember(uiModelConfig, uiMapping.modelIndex) {
        uiModelConfig?.let {
            getModelList(it.modelName).getOrNull(uiMapping.modelIndex)?.takeIf(String::isNotBlank)
                ?: getModelList(it.modelName).firstOrNull()?.takeIf(String::isNotBlank)
        }
    }
    val uiModelMissingVision = uiModelConfig != null && !uiModelConfig.enableDirectImageProcessing

    // 只读能力检查（返回前台时刷新，不触发系统权限申请或虚拟屏启动）
    var resumeTick by remember { mutableIntStateOf(0) }
    var a11yReady by remember { mutableStateOf<Boolean?>(null) }
    var overlayReady by remember { mutableStateOf<Boolean?>(null) }
    var privilegedReady by remember { mutableStateOf<Boolean?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(context.applicationContext, resumeTick) {
        val (a11y, overlay, priv) = withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val a11yOk = runCatching { UIHierarchyManager.isAccessibilityServiceEnabled(appCtx) }.getOrDefault(false)
            val overlayOk = runCatching { Settings.canDrawOverlays(appCtx) }.getOrDefault(false)
            val shizukuOk = runCatching { ShizukuAuthorizer.isShizukuServiceRunning() && ShizukuAuthorizer.hasShizukuPermission() }.getOrDefault(false)
            val rootOk = runCatching { RootAuthorizer.isRooted.value }.getOrDefault(false)
            Triple(a11yOk, overlayOk, shizukuOk || rootOk)
        }
        a11yReady = a11y
        overlayReady = overlay
        privilegedReady = priv
    }

    val statusIndicatorPrefs = remember(context) {
        context.applicationContext.getSharedPreferences("floating_chat_prefs", Context.MODE_PRIVATE)
    }
    var statusIndicatorStyle by remember {
        mutableStateOf(
            runCatching {
                StatusIndicatorStyle.valueOf(
                    statusIndicatorPrefs.getString("status_indicator_style", StatusIndicatorStyle.FULLSCREEN_RAINBOW.name)
                        ?: StatusIndicatorStyle.FULLSCREEN_RAINBOW.name,
                )
            }.getOrDefault(StatusIndicatorStyle.FULLSCREEN_RAINBOW),
        )
    }

    var qualityDraft by remember { mutableFloatStateOf(screenshotQuality.toFloat()) }
    var scaleDraft by remember { mutableFloatStateOf(screenshotScale.toFloat()) }
    LaunchedEffect(screenshotQuality) { qualityDraft = screenshotQuality.toFloat() }
    LaunchedEffect(screenshotScale) { scaleDraft = screenshotScale.toFloat() }

    var savingPlugin by remember { mutableStateOf(false) }
    var showLogsDrawer by remember { mutableStateOf(false) }
    var confirmResetScreenshot by rememberSaveable { mutableStateOf(false) }
    var anchorScrolled by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    val failedMsg = stringResource(R.string.kiyori_settings_operation_failed)
    val savedMsg = stringResource(R.string.settings_saved_message)

    LaunchedEffect(initialAnchor, anchorScrolled) {
        if (!anchorScrolled && initialAnchor != null) {
            anchorScrolled = true
            val idx = when (initialAnchor) {
                KiyoriSettingsAnchor.SCREEN_CONTROL_VIRTUAL_DISPLAY -> 2
                KiyoriSettingsAnchor.SCREEN_CONTROL_SCREENSHOT -> 3
                else -> -1
            }
            if (idx >= 0) {
                listState.animateScrollToItem(idx)
            }
        }
    }

    val mainModeValue: Pair<String, KiyoriSemanticTone?> = when {
        !pluginEnabled -> "插件已关闭" to KiyoriSemanticTone.ORANGE
        a11yReady == null -> "检查中" to null
        a11yReady == true || privilegedReady == true -> "可用" to null
        else -> "需无障碍或高级权限" to KiyoriSemanticTone.ORANGE
    }
    val windowModeValue: Pair<String, KiyoriSemanticTone?> = when {
        !pluginEnabled -> "插件已关闭" to KiyoriSemanticTone.ORANGE
        !virtualDisplayEnabled -> "已关闭" to null
        overlayReady == null || privilegedReady == null -> "检查中" to null
        overlayReady == true && privilegedReady == true -> "可用" to null
        overlayReady == false -> "需悬浮窗权限" to KiyoriSemanticTone.ORANGE
        else -> "需 Shizuku / Root" to KiyoriSemanticTone.ORANGE
    }

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_row_screen_control),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        snackbarHostState = snackbarHostState,
        listState = listState,
        modifier = modifier,
    ) {
        item(key = "sc_readiness") {
            KiyoriHubSettingsSection(
                title = "接管能力检查",
                footer = "主屏接管与小窗接管依赖不同设备能力；此处仅检查当前状态，不会自动启动虚拟屏或发起权限弹窗。",
            ) {
                KiyoriHubSettingsRow(
                    title = "主屏接管",
                    subtitle = "在当前屏幕直接观察并执行点击、滑动与输入",
                    icon = Icons.Outlined.TouchApp,
                    tinted = false,
                    value = mainModeValue.first,
                    valueTone = mainModeValue.second,
                    chevron = false,
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = "小窗接管",
                    subtitle = "在独立虚拟屏小窗内执行任务，减少对主屏操作干扰",
                    icon = Icons.Outlined.PictureInPictureAlt,
                    tinted = false,
                    value = windowModeValue.first,
                    valueTone = windowModeValue.second,
                    chevron = false,
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = "前往系统权限管理",
                    subtitle = "统一查看并开启无障碍、悬浮窗、Shizuku 或 Root",
                    icon = Icons.Outlined.AdminPanelSettings,
                    tinted = false,
                    onClick = openSystemPermissions,
                )
            }
        }

        item(key = "sc_plugin_model") {
            KiyoriHubSettingsSection(
                title = "插件与视觉模型",
            ) {
                KiyoriHubSwitchRow(
                    title = "启用 AI 控屏插件",
                    subtitle = "关闭后对话不注入控屏提示词且不暴露控屏工具",
                    icon = Icons.Outlined.TouchApp,
                    tinted = false,
                    checked = pluginEnabled,
                    enabled = !savingPlugin,
                    onCheckedChange = { enabled ->
                        if (savingPlugin) return@KiyoriHubSwitchRow
                        savingPlugin = true
                        scope.launch {
                            try {
                                val res = NativeScreenControlPlugin.setEnabled(context, enabled)
                                if (res.isFailure) snackbarHostState.showSnackbar(failedMsg)
                            } finally {
                                savingPlugin = false
                            }
                        }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = "控屏模型（UI_CONTROLLER）",
                    subtitle = "用于识别屏幕内容并规划下一步操作",
                    icon = Icons.Outlined.Memory,
                    tinted = false,
                    value = uiModelLabel ?: "未指定",
                    valueTone = if (uiModelMissingVision || uiModelLabel == null) KiyoriSemanticTone.ORANGE else null,
                    onClick = onOpenUiControllerModel,
                )
                if (uiModelMissingVision) {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        AssistantInlineBanner(
                            message = "当前控屏模型未启用识图，可能无法理解屏幕画面。",
                            tone = KiyoriSemanticTone.ORANGE,
                            actionLabel = "检查模型",
                            onAction = onOpenUiControllerModel,
                        )
                    }
                }
            }
        }

        item(key = "sc_virtual_window") {
            KiyoriHubSettingsSection(
                title = "小窗与接管",
                footer = "关闭实验性虚拟屏时保留小窗与码率设置；“无障碍适配模式”独立于 Android 系统无障碍授权。",
            ) {
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.experimental_virtual_display),
                    subtitle = stringResource(R.string.experimental_virtual_display_description),
                    icon = Icons.Outlined.PictureInPictureAlt,
                    tinted = false,
                    checked = virtualDisplayEnabled,
                    modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.SCREEN_CONTROL_VIRTUAL_DISPLAY),
                    onCheckedChange = { enabled ->
                        scope.launch { displayPrefs.saveDisplaySettings(enableExperimentalVirtualDisplay = enabled) }
                    },
                )
                AnimatedVisibility(visible = virtualDisplayEnabled) {
                    Column {
                        KiyoriHubRowDivider(hasLeadingIcon = true)
                        KiyoriSettingsChoiceChipsRow(
                            title = "小窗尺寸预设",
                            options = listOf(
                                SmallWindowSizePreset.COMPACT to "精巧",
                                SmallWindowSizePreset.STANDARD to "标准",
                                SmallWindowSizePreset.LARGE to "大窗",
                            ),
                            selected = smallWindowPreset,
                            onSelect = { preset ->
                                scope.launch { displayPrefs.saveDisplaySettings(smallWindowSizePreset = preset) }
                            },
                        )
                        KiyoriHubRowDivider(hasLeadingIcon = false)
                        KiyoriSettingsChoiceChipsRow(
                            title = "任务结束后小窗行为",
                            options = listOf(
                                ScreenControlFinishBehavior.AUTO_DOCK to ScreenControlFinishBehavior.AUTO_DOCK.label,
                                ScreenControlFinishBehavior.KEEP_OPEN to ScreenControlFinishBehavior.KEEP_OPEN.label,
                                ScreenControlFinishBehavior.AUTO_DESTROY to ScreenControlFinishBehavior.AUTO_DESTROY.label,
                            ),
                            selected = finishBehavior,
                            onSelect = { behavior ->
                                scope.launch { displayPrefs.saveDisplaySettings(screenControlFinishBehavior = behavior) }
                            },
                        )
                        KiyoriHubRowDivider(hasLeadingIcon = false)
                        KiyoriHubSwitchRow(
                            title = "小窗边缘流光动效",
                            subtitle = "执行小窗接管时在画面内缘显示柔和状态光效",
                            checked = auraGlow,
                            onCheckedChange = { glow ->
                                scope.launch { displayPrefs.saveDisplaySettings(enableSmallWindowAuraGlow = glow) }
                            },
                        )
                        KiyoriHubRowDivider(hasLeadingIcon = false)
                        KiyoriSettingsChoiceChipsRow(
                            title = stringResource(R.string.global_display_virtual_screen_bitrate),
                            options = listOf(
                                1500 to "1.5 Mbps",
                                3000 to "3 Mbps",
                                5000 to "5 Mbps",
                                10000 to "10 Mbps",
                                20000 to "20 Mbps",
                            ),
                            selected = bitrateKbps,
                            onSelect = { kbps ->
                                scope.launch { displayPrefs.saveDisplaySettings(virtualDisplayBitrateKbps = kbps) }
                            },
                        )
                    }
                }
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriSettingsChoiceChipsRow(
                    title = stringResource(R.string.global_display_status_indicator_style),
                    options = listOf(
                        StatusIndicatorStyle.FULLSCREEN_RAINBOW to stringResource(R.string.display_rainbow_border),
                        StatusIndicatorStyle.TOP_BAR to stringResource(R.string.display_top_hint),
                    ),
                    selected = statusIndicatorStyle,
                    onSelect = { style ->
                        statusIndicatorStyle = style
                        statusIndicatorPrefs.edit().putString("status_indicator_style", style.name).apply()
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.ui_accessibility_mode),
                    subtitle = stringResource(R.string.ui_accessibility_mode_description),
                    icon = Icons.Outlined.Visibility,
                    tinted = false,
                    checked = uiAccessibilityMode,
                    onCheckedChange = { enabled ->
                        scope.launch { userPrefs.saveUiAccessibilityMode(enabled) }
                    },
                )
            }
        }

        item(key = "sc_screenshot") {
            val normalizedFormat = if (screenshotFormat.equals("PNG", ignoreCase = true)) "PNG" else "JPG"
            KiyoriHubSettingsSection(
                title = "截图传输",
                footer = "降低分辨率可减少传输量，也可能让小字更难辨认。切换到 PNG 时保留原有 JPG 压缩质量设置。",
                modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.SCREEN_CONTROL_SCREENSHOT),
            ) {
                KiyoriSettingsChoiceChipsRow(
                    title = stringResource(R.string.global_display_image_format),
                    options = listOf(
                        "PNG" to stringResource(R.string.display_png_default),
                        "JPG" to stringResource(R.string.display_jpg_smaller),
                    ),
                    selected = normalizedFormat,
                    onSelect = { fmt ->
                        scope.launch { displayPrefs.saveDisplaySettings(screenshotFormat = fmt) }
                    },
                )
                if (normalizedFormat == "JPG") {
                    KiyoriHubRowDivider(hasLeadingIcon = false)
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.global_display_image_quality),
                        value = qualityDraft,
                        valueRange = 50f..100f,
                        valueLabel = "${qualityDraft.roundToInt()}%",
                        defaultValue = 75f,
                        onValueChange = { qualityDraft = it.roundToInt().toFloat() },
                        onValueChangeFinished = { committed ->
                            scope.launch {
                                displayPrefs.saveDisplaySettings(screenshotQuality = committed.roundToInt().coerceIn(50, 100))
                            }
                        },
                        onReset = {
                            qualityDraft = 75f
                            scope.launch { displayPrefs.saveDisplaySettings(screenshotQuality = 75) }
                        },
                    )
                }
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.global_display_resolution_scale),
                    value = scaleDraft,
                    valueRange = 50f..100f,
                    valueLabel = "${scaleDraft.roundToInt()}%",
                    defaultValue = 75f,
                    onValueChange = { scaleDraft = it.roundToInt().toFloat() },
                    onValueChangeFinished = { committed ->
                        scope.launch {
                            displayPrefs.saveDisplaySettings(screenshotScalePercent = committed.roundToInt().coerceIn(50, 100))
                        }
                    },
                    onReset = {
                        scaleDraft = 75f
                        scope.launch { displayPrefs.saveDisplaySettings(screenshotScalePercent = 75) }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = "恢复默认截图参数",
                    subtitle = "仅重置截图格式（JPG）、质量（75%）与缩放（75%），不影响小窗、权限与其他设置",
                    icon = Icons.Outlined.RestartAlt,
                    tinted = false,
                    chevron = false,
                    onClick = { confirmResetScreenshot = true },
                )
            }
        }

        item(key = "sc_logs_debug") {
            KiyoriHubSettingsSection(
                title = "记录与调试",
            ) {
                KiyoriHubSettingsRow(
                    title = "控屏操作记录",
                    subtitle = if (taskRecords.isEmpty()) "还没有控屏记录" else "最近共 ${taskRecords.size} 条任务记录",
                    icon = Icons.Outlined.History,
                    tinted = false,
                    value = if (taskRecords.isEmpty()) null else "${taskRecords.size} 条",
                    onClick = { showLogsDrawer = true },
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = "UI 调试器",
                    subtitle = "实时查看界面层级与元素属性",
                    icon = Icons.Outlined.BugReport,
                    tinted = false,
                    onClick = onOpenUiDebugger,
                )
            }
        }

        item(key = "sc_bottom_spacer") {
            Spacer(Modifier.height(12.dp))
        }
    }
    }

    if (confirmResetScreenshot) {
        KiyoriConfirmDialog(
            title = "恢复默认截图参数？",
            message = "将恢复截图格式为 JPG、质量 75%、缩放 75%。小窗设置、最近应用、插件状态、Root 权限与通知均保持不变。",
            confirmText = "恢复默认",
            onConfirm = {
                confirmResetScreenshot = false
                scope.launch {
                    try {
                        displayPrefs.saveDisplaySettings(
                            screenshotFormat = "JPG",
                            screenshotQuality = 75,
                            screenshotScalePercent = 75,
                        )
                        snackbarHostState.showSnackbar(savedMsg)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        snackbarHostState.showSnackbar(failedMsg)
                    }
                }
            },
            onDismiss = { confirmResetScreenshot = false },
        )
    }

    if (showLogsDrawer) {
        ScreenControlLogsDrawer(
            records = taskRecords,
            onDismiss = { showLogsDrawer = false },
        )
    }
}

@Composable
private fun ScreenControlLogsDrawer(
    records: List<PhoneAutomationTaskRecord>,
    onDismiss: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(
            title = "控屏操作记录",
            onClose = dismiss,
        ) {
            if (records.isEmpty()) {
                Text(
                    text = "还没有控屏记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    records.take(30).forEachIndexed { idx, record ->
                        val statusLabel = when (record.status) {
                            PhoneAutomationTaskStatus.RUNNING -> "进行中"
                            PhoneAutomationTaskStatus.VERIFIED -> "已核验完成"
                            PhoneAutomationTaskStatus.UNVERIFIED -> "未确认完成"
                            PhoneAutomationTaskStatus.FAILED -> "失败"
                            PhoneAutomationTaskStatus.CANCELLED -> "已取消"
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = record.intent.ifBlank { "控屏任务" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "$statusLabel · ${timeFmt.format(Date(record.startedAtMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (record.status == PhoneAutomationTaskStatus.FAILED) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        colors.secondaryText
                                    },
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                            Text(
                                text = "共 ${record.steps.size} 步${record.finalMessage.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (idx != records.take(30).lastIndex) {
                            HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
                        }
                    }
                }
            }
        }
    }
}
