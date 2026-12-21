package com.kiyori.feature.settings.screens

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.preferences.AndroidPermissionPreferences
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.RootCommandExecutionMode
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.preferences.VisualAnswerDensity
import com.kiyori.data.preferences.androidPermissionPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.settings.components.AssistantInlineBanner
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.feature.settings.components.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.platform.services.floating.StatusIndicatorStyle
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.extensions.plugins.visualanswer.NativeVisualAnswerPlugin
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import com.kiyori.ui.components.settings.KiyoriSettingsSwitchRow
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class GlobalDisplaySection(val labelRes: Int) {
    CHAT_INPUT(R.string.ki_display_tab_chat),
    SCREEN_ALERTS(R.string.ki_display_tab_screen),
    RUNTIME_SYSTEM(R.string.ki_display_tab_runtime),
}

@Composable
fun GlobalDisplaySettingsScreen(
    onBackPressed: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val displayPreferencesManager = remember { DisplayPreferencesManager.getInstance(context) }
    val apiPreferences = remember { ApiPreferences.getInstance(context) }
    val userPreferences = remember { UserPreferencesManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val feedback = rememberKiyoriSnackbarFeedback()
    var selectedSection by rememberSaveable { mutableStateOf(GlobalDisplaySection.CHAT_INPUT) }

    val toolCollapseMode by displayPreferencesManager.toolCollapseMode.collectAsState(initial = ToolCollapseMode.ALL)
    val showFpsCounter by displayPreferencesManager.showFpsCounter.collectAsState(initial = false)
    val enableReplyNotification by displayPreferencesManager.enableReplyNotification.collectAsState(initial = true)
    val enableReplyNotificationSound by displayPreferencesManager.enableReplyNotificationSound.collectAsState(initial = false)
    val enableReplyNotificationVibration by displayPreferencesManager.enableReplyNotificationVibration.collectAsState(initial = false)
    val enableEnterToSend by displayPreferencesManager.enableEnterToSend.collectAsState(initial = false)
    val enableNavigationAnimation by displayPreferencesManager.enableNavigationAnimation.collectAsState(initial = true)
    val startWithNewChat by displayPreferencesManager.startWithNewChat.collectAsState(initial = false)
    val enableVisualAnswers by displayPreferencesManager.enableVisualAnswers.collectAsState(initial = true)
    val visualAnswerDensity by displayPreferencesManager.visualAnswerDensity.collectAsState(initial = VisualAnswerDensity.AUTO)
    val enableBackgroundKeepAlive by displayPreferencesManager.enableBackgroundKeepAlive.collectAsState(initial = false)
    val enableExperimentalVirtualDisplay by displayPreferencesManager.enableExperimentalVirtualDisplay.collectAsState(initial = true)
    val hideRuntimeTaskView by displayPreferencesManager.hideRuntimeTaskView.collectAsState(initial = false)
    val globalUserName by displayPreferencesManager.globalUserName.collectAsState(initial = null)
    val screenshotFormat by displayPreferencesManager.screenshotFormat.collectAsState(initial = "JPG")
    val screenshotQuality by displayPreferencesManager.screenshotQuality.collectAsState(initial = 75)
    val screenshotScalePercent by displayPreferencesManager.screenshotScalePercent.collectAsState(initial = 75)
    val visitWebWaitSeconds by displayPreferencesManager.visitWebWaitSeconds.collectAsState(initial = 0)
    val toolPkgHookTimeoutSeconds by displayPreferencesManager.toolPkgHookTimeoutSeconds.collectAsState(initial = 10)
    val virtualDisplayBitrateKbps by displayPreferencesManager.virtualDisplayBitrateKbps.collectAsState(initial = 3000)
    val keepScreenOn by apiPreferences.keepScreenOnFlow.collectAsState(initial = true)
    val convertLongPastedTextToFile by userPreferences.convertLongPastedTextToFile.collectAsState(initial = true)
    val longPastedTextFileThreshold by
        userPreferences.longPastedTextFileThreshold.collectAsState(
            initial = UserPreferencesManager.DEFAULT_LONG_PASTED_TEXT_FILE_THRESHOLD,
        )
    val uiAccessibilityMode by userPreferences.uiAccessibilityMode.collectAsState(initial = false)
    val preferredPermissionLevel by androidPermissionPreferences.preferredPermissionLevelFlow.collectAsState(initial = null)
    val rootExecutionMode by androidPermissionPreferences.rootExecutionModeFlow.collectAsState(initial = RootCommandExecutionMode.AUTO)
    val customSuCommand by androidPermissionPreferences.customSuCommandFlow.collectAsState(initial = AndroidPermissionPreferences.DEFAULT_SU_COMMAND)

    var userNameInput by remember { mutableStateOf(globalUserName ?: "") }
    var customSuCommandInput by remember { mutableStateOf(customSuCommand) }
    var showResetConfirmation by remember { mutableStateOf(false) }
    var resetBusy by remember { mutableStateOf(false) }
    var resetFailed by remember { mutableStateOf(false) }

    // 滑块本地草稿：拖动流畅不频繁写盘，松手时统一持久化。
    var thresholdSliderValue by remember { mutableFloatStateOf(longPastedTextFileThreshold.toFloat()) }
    var visitWebWaitSliderValue by remember { mutableFloatStateOf(visitWebWaitSeconds.toFloat()) }
    var toolPkgHookTimeoutSliderValue by remember { mutableFloatStateOf(toolPkgHookTimeoutSeconds.toFloat()) }
    var qualitySliderValue by remember { mutableFloatStateOf(screenshotQuality.toFloat()) }
    var scaleSliderValue by remember { mutableFloatStateOf(screenshotScalePercent.toFloat()) }

    LaunchedEffect(globalUserName) { userNameInput = globalUserName ?: "" }
    LaunchedEffect(customSuCommand) { customSuCommandInput = customSuCommand }
    LaunchedEffect(longPastedTextFileThreshold) { thresholdSliderValue = longPastedTextFileThreshold.toFloat() }
    LaunchedEffect(visitWebWaitSeconds) { visitWebWaitSliderValue = visitWebWaitSeconds.toFloat() }
    LaunchedEffect(toolPkgHookTimeoutSeconds) { toolPkgHookTimeoutSliderValue = toolPkgHookTimeoutSeconds.toFloat() }
    LaunchedEffect(screenshotQuality) { qualitySliderValue = screenshotQuality.toFloat() }
    LaunchedEffect(screenshotScalePercent) { scaleSliderValue = screenshotScalePercent.toFloat() }
    LaunchedEffect(selectedSection) { scrollState.scrollTo(0) }

    val statusIndicatorPrefs = remember {
        context.getSharedPreferences("floating_chat_prefs", Context.MODE_PRIVATE)
    }
    var statusIndicatorStyle by remember {
        mutableStateOf(
            run {
                val defaultName = StatusIndicatorStyle.FULLSCREEN_RAINBOW.name
                val stored = statusIndicatorPrefs.getString("status_indicator_style", defaultName)
                try {
                    StatusIndicatorStyle.valueOf(stored ?: defaultName)
                } catch (_: IllegalArgumentException) {
                    StatusIndicatorStyle.FULLSCREEN_RAINBOW
                }
            },
        )
    }

    val isUserNameDirty = userNameInput != (globalUserName ?: "")
    val isSuDirty = customSuCommandInput.trim() != customSuCommand.trim()
    val sectionLabels = GlobalDisplaySection.entries.map { stringResource(it.labelRes) }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_global_display_settings),
        onBack = onBackPressed,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            AssistantSections(
                titles = sectionLabels,
                selected = selectedSection.ordinal,
                onSelect = { selectedSection = GlobalDisplaySection.entries[it] },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (selectedSection) {
                    GlobalDisplaySection.CHAT_INPUT -> {
                        KiyoriSettingsSectionCard(
                            title = stringResource(R.string.message_display_settings),
                            icon = Icons.AutoMirrored.Filled.Message,
                            iconTone = KiyoriSemanticTone.BLUE,
                        ) {
                            KiyoriSettingsChoiceChipsRow(
                                title = stringResource(id = R.string.tool_collapse_mode_title),
                                description = stringResource(id = R.string.tool_collapse_mode_desc),
                                options = listOf(
                                    ToolCollapseMode.READ_ONLY to stringResource(R.string.tool_collapse_mode_read_only),
                                    ToolCollapseMode.ALL to stringResource(R.string.tool_collapse_mode_all),
                                    ToolCollapseMode.FULL to stringResource(R.string.tool_collapse_mode_full),
                                ),
                                selected = toolCollapseMode,
                                onSelect = { selectedMode ->
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(toolCollapseMode = selectedMode)
                                    }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.visual_answers_title),
                                description = stringResource(R.string.visual_answers_desc),
                                checked = enableVisualAnswers,
                                onCheckedChange = { enabled ->
                                    NativeVisualAnswerPlugin.setEnabledAsync(context, enabled)
                                },
                            )
                            AnimatedVisibility(visible = enableVisualAnswers) {
                                KiyoriSettingsChoiceChipsRow(
                                    title = stringResource(R.string.visual_answers_density_title),
                                    description = stringResource(R.string.visual_answers_density_desc),
                                    options = listOf(
                                        VisualAnswerDensity.COMPACT to stringResource(R.string.visual_answers_density_compact),
                                        VisualAnswerDensity.AUTO to stringResource(R.string.visual_answers_density_auto),
                                        VisualAnswerDensity.RICH to stringResource(R.string.visual_answers_density_rich),
                                    ),
                                    selected = visualAnswerDensity,
                                    onSelect = { density ->
                                        NativeVisualAnswerPlugin.setDensityAsync(context, density)
                                    },
                                )
                            }
                            KiyoriSettingsSectionDivider()
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                KiyoriOutlinedTextField(
                                    value = userNameInput,
                                    onValueChange = { userNameInput = it },
                                    label = { Text(stringResource(R.string.global_user_name)) },
                                    supportingText = if (isUserNameDirty) {
                                        { Text(stringResource(R.string.ki_display_unsaved_hint)) }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                                    trailingIcon = {
                                        if (isUserNameDirty) {
                                            IconButton(
                                                onClick = {
                                                    scope.launch {
                                                        displayPreferencesManager.saveDisplaySettings(globalUserName = userNameInput)
                                                        feedback.show(resources.getString(R.string.settings_saved_message))
                                                    }
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Save,
                                                    contentDescription = stringResource(R.string.save),
                                                )
                                            }
                                        } else if (userNameInput.isNotEmpty()) {
                                            IconButton(
                                                onClick = {
                                                    userNameInput = ""
                                                    scope.launch {
                                                        displayPreferencesManager.saveDisplaySettings(globalUserName = "")
                                                    }
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Clear,
                                                    contentDescription = stringResource(R.string.clear),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.enable_enter_to_send),
                                description = stringResource(R.string.enable_enter_to_send_description),
                                checked = enableEnterToSend,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(enableEnterToSend = it) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.start_with_new_chat),
                                description = stringResource(R.string.start_with_new_chat_description),
                                checked = startWithNewChat,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(startWithNewChat = it) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.long_pasted_text_to_file),
                                description = stringResource(R.string.long_pasted_text_to_file_desc),
                                checked = convertLongPastedTextToFile,
                                onCheckedChange = {
                                    scope.launch { userPreferences.saveConvertLongPastedTextToFile(it) }
                                },
                            )
                            AnimatedVisibility(visible = convertLongPastedTextToFile) {
                                Column {
                                    KiyoriSettingsSectionDivider()
                                    val normalizedThreshold =
                                        ((thresholdSliderValue / 1_000f).roundToInt() * 1_000).coerceIn(1_000, 100_000)
                                    KiyoriSettingsSliderRow(
                                        title = stringResource(R.string.long_pasted_text_threshold),
                                        description = stringResource(R.string.long_pasted_text_threshold_desc),
                                        value = normalizedThreshold.toFloat(),
                                        valueRange = 1_000f..100_000f,
                                        steps = 98,
                                        valueLabel = stringResource(R.string.long_pasted_text_threshold_value, normalizedThreshold),
                                        defaultValue = UserPreferencesManager.DEFAULT_LONG_PASTED_TEXT_FILE_THRESHOLD.toFloat(),
                                        onValueChange = { raw ->
                                            thresholdSliderValue =
                                                ((raw / 1_000f).roundToInt() * 1_000).coerceIn(1_000, 100_000).toFloat()
                                        },
                                        onValueChangeFinished = { committed ->
                                            val target = ((committed / 1_000f).roundToInt() * 1_000).coerceIn(1_000, 100_000)
                                            scope.launch { userPreferences.saveLongPastedTextFileThreshold(target) }
                                        },
                                        onReset = {
                                            val def = UserPreferencesManager.DEFAULT_LONG_PASTED_TEXT_FILE_THRESHOLD
                                            thresholdSliderValue = def.toFloat()
                                            scope.launch { userPreferences.saveLongPastedTextFileThreshold(def) }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    GlobalDisplaySection.SCREEN_ALERTS -> {
                        KiyoriSettingsSectionCard(
                            title = stringResource(R.string.ki_display_screen_section_title),
                            icon = Icons.Outlined.Visibility,
                            iconTone = KiyoriSemanticTone.GREEN,
                        ) {
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.keep_screen_on),
                                description = stringResource(R.string.keep_screen_on_description),
                                checked = keepScreenOn,
                                onCheckedChange = {
                                    scope.launch { apiPreferences.saveKeepScreenOn(it) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.enable_navigation_animation),
                                description = stringResource(R.string.enable_navigation_animation_description),
                                checked = enableNavigationAnimation,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(enableNavigationAnimation = it) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.show_fps_counter),
                                description = stringResource(R.string.show_fps_counter_description),
                                checked = showFpsCounter,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(showFpsCounter = it) }
                                },
                            )
                        }

                        KiyoriSettingsSectionCard(
                            title = stringResource(R.string.global_display_section_feedback_title),
                            icon = Icons.Outlined.Notifications,
                            iconTone = KiyoriSemanticTone.PURPLE,
                        ) {
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.enable_reply_notification),
                                description = stringResource(R.string.enable_reply_notification_description),
                                checked = enableReplyNotification,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(enableReplyNotification = it) }
                                },
                            )
                            if (!enableReplyNotification) {
                                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                                    AssistantInlineBanner(
                                        message = stringResource(R.string.ki_display_notify_disabled_hint),
                                        tone = KiyoriSemanticTone.ORANGE,
                                    )
                                }
                            }
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.enable_reply_notification_sound),
                                description = stringResource(R.string.enable_reply_notification_sound_description),
                                checked = enableReplyNotificationSound,
                                enabled = enableReplyNotification,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(enableReplyNotificationSound = it) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.enable_reply_notification_vibration),
                                description = stringResource(R.string.enable_reply_notification_vibration_description),
                                checked = enableReplyNotificationVibration,
                                enabled = enableReplyNotification,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(enableReplyNotificationVibration = it) }
                                },
                            )
                        }
                    }

                    GlobalDisplaySection.RUNTIME_SYSTEM -> {
                        KiyoriSettingsSectionCard(
                            title = stringResource(R.string.global_display_section_extensions_title),
                            icon = Icons.Outlined.Extension,
                            iconTone = KiyoriSemanticTone.CYAN,
                        ) {
                            KiyoriSettingsSliderRow(
                                title = stringResource(R.string.visit_web_wait_time_title),
                                description = stringResource(R.string.visit_web_wait_time_description),
                                value = visitWebWaitSliderValue,
                                valueRange = 0f..10f,
                                steps = 9,
                                valueLabel = stringResource(R.string.visit_web_wait_time_value, visitWebWaitSliderValue.roundToInt()),
                                defaultValue = 0f,
                                onValueChange = { visitWebWaitSliderValue = it.roundToInt().toFloat() },
                                onValueChangeFinished = { committed ->
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(
                                            visitWebWaitSeconds = committed.roundToInt().coerceIn(0, 10),
                                        )
                                    }
                                },
                                onReset = {
                                    visitWebWaitSliderValue = 0f
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(visitWebWaitSeconds = 0) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSliderRow(
                                title = stringResource(R.string.toolpkg_hook_timeout_title),
                                description = stringResource(R.string.toolpkg_hook_timeout_description),
                                value = toolPkgHookTimeoutSliderValue,
                                valueRange = 1f..60f,
                                steps = 58,
                                valueLabel = stringResource(R.string.toolpkg_hook_timeout_value, toolPkgHookTimeoutSliderValue.roundToInt()),
                                defaultValue = 10f,
                                onValueChange = { toolPkgHookTimeoutSliderValue = it.roundToInt().toFloat() },
                                onValueChangeFinished = { committed ->
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(
                                            toolPkgHookTimeoutSeconds = committed.roundToInt().coerceIn(1, 60),
                                        )
                                    }
                                },
                                onReset = {
                                    toolPkgHookTimeoutSliderValue = 10f
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(toolPkgHookTimeoutSeconds = 10) }
                                },
                            )
                        }

                        KiyoriSettingsSectionCard(
                            title = stringResource(id = R.string.global_display_automation_behavior),
                            icon = Icons.Default.AutoAwesome,
                            iconTone = KiyoriSemanticTone.ORANGE,
                        ) {
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.ui_accessibility_mode),
                                description = stringResource(R.string.ui_accessibility_mode_description),
                                checked = uiAccessibilityMode,
                                onCheckedChange = {
                                    scope.launch { userPreferences.saveUiAccessibilityMode(it) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.enable_background_keep_alive),
                                description = stringResource(R.string.enable_background_keep_alive_description),
                                checked = enableBackgroundKeepAlive,
                                onCheckedChange = {
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(enableBackgroundKeepAlive = it)
                                        AIForegroundService.refreshBackgroundKeepAlive(context)
                                    }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.experimental_virtual_display),
                                description = stringResource(R.string.experimental_virtual_display_description),
                                checked = enableExperimentalVirtualDisplay,
                                onCheckedChange = {
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(enableExperimentalVirtualDisplay = it)
                                    }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSwitchRow(
                                title = stringResource(R.string.hide_runtime_task_view),
                                description = stringResource(R.string.hide_runtime_task_view_description),
                                checked = hideRuntimeTaskView,
                                onCheckedChange = {
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(hideRuntimeTaskView = it) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsChoiceChipsRow(
                                title = stringResource(id = R.string.global_display_virtual_screen_bitrate),
                                options = listOf(
                                    1500 to "1.5 Mbps",
                                    3000 to "3 Mbps",
                                    5000 to "5 Mbps",
                                    10000 to "10 Mbps",
                                    20000 to "20 Mbps",
                                ),
                                selected = virtualDisplayBitrateKbps,
                                onSelect = { bitrate ->
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(virtualDisplayBitrateKbps = bitrate) }
                                },
                            )
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsChoiceChipsRow(
                                title = stringResource(id = R.string.global_display_status_indicator_style),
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
                            KiyoriSettingsSectionDivider()
                            val normalizedFormat = if (screenshotFormat.equals("PNG", ignoreCase = true)) "PNG" else "JPG"
                            KiyoriSettingsChoiceChipsRow(
                                title = stringResource(id = R.string.global_display_screenshot_settings),
                                description = stringResource(id = R.string.global_display_image_format),
                                options = listOf(
                                    "PNG" to stringResource(R.string.display_png_default),
                                    "JPG" to stringResource(R.string.display_jpg_smaller),
                                ),
                                selected = normalizedFormat,
                                onSelect = { fmt ->
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(screenshotFormat = fmt) }
                                },
                            )
                            if (normalizedFormat == "JPG") {
                                KiyoriSettingsSectionDivider()
                                KiyoriSettingsSliderRow(
                                    title = stringResource(id = R.string.global_display_image_quality),
                                    value = qualitySliderValue,
                                    valueRange = 50f..100f,
                                    valueLabel = "${qualitySliderValue.roundToInt()}%",
                                    defaultValue = 75f,
                                    onValueChange = { qualitySliderValue = it.roundToInt().toFloat() },
                                    onValueChangeFinished = { committed ->
                                        scope.launch {
                                            displayPreferencesManager.saveDisplaySettings(
                                                screenshotQuality = committed.roundToInt().coerceIn(50, 100),
                                            )
                                        }
                                    },
                                    onReset = {
                                        qualitySliderValue = 75f
                                        scope.launch { displayPreferencesManager.saveDisplaySettings(screenshotQuality = 75) }
                                    },
                                )
                            }
                            KiyoriSettingsSectionDivider()
                            KiyoriSettingsSliderRow(
                                title = stringResource(id = R.string.global_display_resolution_scale),
                                value = scaleSliderValue,
                                valueRange = 50f..100f,
                                valueLabel = "${scaleSliderValue.roundToInt()}%",
                                defaultValue = 75f,
                                onValueChange = { scaleSliderValue = it.roundToInt().toFloat() },
                                onValueChangeFinished = { committed ->
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(
                                            screenshotScalePercent = committed.roundToInt().coerceIn(50, 100),
                                        )
                                    }
                                },
                                onReset = {
                                    scaleSliderValue = 75f
                                    scope.launch { displayPreferencesManager.saveDisplaySettings(screenshotScalePercent = 75) }
                                },
                            )

                            if (preferredPermissionLevel == AndroidPermissionLevel.ROOT) {
                                KiyoriSettingsSectionDivider()
                                KiyoriSettingsChoiceChipsRow(
                                    title = stringResource(id = R.string.root_execution_mode_title),
                                    description = stringResource(id = R.string.root_execution_mode_description),
                                    options = listOf(
                                        RootCommandExecutionMode.AUTO to stringResource(R.string.root_execution_mode_auto),
                                        RootCommandExecutionMode.FORCE_LIBSU to stringResource(R.string.root_execution_mode_force_libsu),
                                        RootCommandExecutionMode.FORCE_EXEC to stringResource(R.string.root_execution_mode_force_exec),
                                    ),
                                    selected = rootExecutionMode,
                                    onSelect = { mode ->
                                        scope.launch { androidPermissionPreferences.saveRootExecutionMode(mode) }
                                    },
                                )
                                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    KiyoriOutlinedTextField(
                                        value = customSuCommandInput,
                                        onValueChange = { customSuCommandInput = it },
                                        label = { Text(stringResource(id = R.string.root_custom_su_command)) },
                                        supportingText = {
                                            Text(
                                                stringResource(
                                                    if (isSuDirty) R.string.ki_display_unsaved_hint
                                                    else R.string.root_custom_su_command_description,
                                                ),
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                                        trailingIcon = {
                                            if (isSuDirty) {
                                                IconButton(
                                                    onClick = {
                                                        scope.launch {
                                                            androidPermissionPreferences.saveCustomSuCommand(customSuCommandInput)
                                                            feedback.show(resources.getString(R.string.settings_saved_message))
                                                        }
                                                    },
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Save,
                                                        contentDescription = stringResource(id = R.string.save),
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        KiyoriSettingsSectionCard(
                            title = stringResource(R.string.ki_display_reset_section_title),
                            subtitle = stringResource(R.string.ki_display_reset_section_desc),
                            icon = Icons.Default.RestartAlt,
                            iconTone = KiyoriSemanticTone.RED,
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        resetFailed = false
                                        showResetConfirmation = true
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    shape = KiyoriUiShapes.control,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RestartAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.reset_all_display_settings))
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showResetConfirmation) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!resetBusy) showResetConfirmation = false },
            title = { Text(stringResource(R.string.reset_all_display_settings)) },
            text = {
                Text(
                    stringResource(
                        if (resetFailed) R.string.kiyori_settings_operation_failed else R.string.kiyori_display_reset_confirm,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !resetBusy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        resetBusy = true
                        scope.launch {
                            try {
                                displayPreferencesManager.resetDisplaySettings()
                                androidPermissionPreferences.resetRootExecutionSettings()
                                // 同步重置本页涉及的跨存储偏好，避免“重置全部显示设置”后遗留旧状态。
                                apiPreferences.saveKeepScreenOn(true)
                                userPreferences.saveConvertLongPastedTextToFile(true)
                                userPreferences.saveLongPastedTextFileThreshold(
                                    UserPreferencesManager.DEFAULT_LONG_PASTED_TEXT_FILE_THRESHOLD,
                                )
                                userPreferences.saveUiAccessibilityMode(false)
                                statusIndicatorPrefs.edit().remove("status_indicator_style").apply()
                                statusIndicatorStyle = StatusIndicatorStyle.FULLSCREEN_RAINBOW
                                AIForegroundService.refreshBackgroundKeepAlive(context)
                                showResetConfirmation = false
                                feedback.show(resources.getString(R.string.global_display_reset_done))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                AppLogger.e("GlobalDisplaySettings", "Display reset failed", error)
                                resetFailed = true
                            } finally {
                                resetBusy = false
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.reset_to_default))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !resetBusy,
                    onClick = { showResetConfirmation = false },
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
