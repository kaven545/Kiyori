package com.kiyori.feature.settings.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.data.preferences.ApiPreferences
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
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 对话与输入（对齐定稿 §4.5）：
 * 承接原 GlobalDisplaySettingsScreen 的对话启动、回车发送、长粘贴转文件与屏幕常亮。
 */
@Composable
internal fun AgentInteractionSettingsScreen(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val scope = rememberCoroutineScope()
    val displayPreferences = remember(context) { DisplayPreferencesManager.getInstance(context.applicationContext) }
    val userPreferences = remember(context) { UserPreferencesManager.getInstance(context.applicationContext) }
    val apiPreferences = remember(context) { ApiPreferences.getInstance(context.applicationContext) }

    val startWithNewChat by displayPreferences.startWithNewChat.collectAsState(initial = false)
    val enableEnterToSend by displayPreferences.enableEnterToSend.collectAsState(initial = false)
    val convertLongPastedTextToFile by userPreferences.convertLongPastedTextToFile.collectAsState(initial = true)
    val longPastedTextFileThreshold by userPreferences.longPastedTextFileThreshold.collectAsState(
        initial = UserPreferencesManager.DEFAULT_LONG_PASTED_TEXT_FILE_THRESHOLD,
    )
    val keepScreenOn by apiPreferences.keepScreenOnFlow.collectAsState(initial = true)

    var thresholdSliderValue by remember { mutableFloatStateOf(longPastedTextFileThreshold.toFloat()) }
    LaunchedEffect(longPastedTextFileThreshold) {
        thresholdSliderValue = longPastedTextFileThreshold.toFloat()
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_row_interaction),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "interaction_chat_input") {
            KiyoriHubSettingsSection(
                title = "对话启动与输入",
            ) {
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.start_with_new_chat),
                    subtitle = stringResource(R.string.start_with_new_chat_description),
                    checked = startWithNewChat,
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferences.saveDisplaySettings(startWithNewChat = enabled) }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.enable_enter_to_send),
                    subtitle = stringResource(R.string.enable_enter_to_send_description),
                    checked = enableEnterToSend,
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferences.saveDisplaySettings(enableEnterToSend = enabled) }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.long_pasted_text_to_file),
                    subtitle = stringResource(R.string.long_pasted_text_to_file_desc),
                    checked = convertLongPastedTextToFile,
                    onCheckedChange = { enabled ->
                        scope.launch { userPreferences.saveConvertLongPastedTextToFile(enabled) }
                    },
                )
                AnimatedVisibility(visible = convertLongPastedTextToFile) {
                    Column {
                        KiyoriHubRowDivider(hasLeadingIcon = false)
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

        item(key = "interaction_screen") {
            KiyoriHubSettingsSection(
                title = "会话屏幕",
            ) {
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.keep_screen_on),
                    subtitle = stringResource(R.string.keep_screen_on_description),
                    checked = keepScreenOn,
                    onCheckedChange = { enabled ->
                        scope.launch { apiPreferences.saveKeepScreenOn(enabled) }
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * 通知与后台（对齐定稿 §4.5）：
 * - 回复通知总开关控制提示音/振动启用状态，并检测系统级通知权限；
 * - 后台保活持久化后仅触发一次 AIForegroundService.refreshBackgroundKeepAlive，失败显式提示并支持重试。
 */
@Composable
internal fun AgentNotificationSettingsScreen(
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val openSystemPermissions = LocalOpenKiyoriSystemPermissions.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val displayPreferences = remember(context) { DisplayPreferencesManager.getInstance(context.applicationContext) }

    val enableReplyNotification by displayPreferences.enableReplyNotification.collectAsState(initial = true)
    val enableReplyNotificationSound by displayPreferences.enableReplyNotificationSound.collectAsState(initial = false)
    val enableReplyNotificationVibration by displayPreferences.enableReplyNotificationVibration.collectAsState(initial = false)
    val enableBackgroundKeepAlive by displayPreferences.enableBackgroundKeepAlive.collectAsState(initial = false)
    val hideRuntimeTaskView by displayPreferences.hideRuntimeTaskView.collectAsState(initial = false)

    val systemNotificationsEnabled = remember(context) {
        runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(true)
    }
    var keepAliveBusy by remember { mutableStateOf(false) }
    var keepAliveRefreshError by remember { mutableStateOf<String?>(null) }
    var anchorScrolled by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    LaunchedEffect(initialAnchor, anchorScrolled, systemNotificationsEnabled) {
        if (!anchorScrolled && initialAnchor != null) {
            val offset = if (!systemNotificationsEnabled) 1 else 0
            val idx = when (initialAnchor) {
                KiyoriSettingsAnchor.NOTIFY_SOUND -> offset
                KiyoriSettingsAnchor.NOTIFY_KEEP_ALIVE,
                KiyoriSettingsAnchor.NOTIFY_HIDE_RECENT -> offset + 1
                else -> -1
            }
            if (idx >= 0) {
                anchorScrolled = true
                listState.animateScrollToItem(idx)
            }
        }
    }

    fun applyKeepAlive(enabled: Boolean) {
        if (keepAliveBusy) return
        keepAliveBusy = true
        keepAliveRefreshError = null
        scope.launch {
            try {
                displayPreferences.saveDisplaySettings(enableBackgroundKeepAlive = enabled)
                AIForegroundService.refreshBackgroundKeepAlive(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                keepAliveRefreshError = "偏好已保存，但后台保活服务状态刷新失败。请检查通知与电池优化权限后重试。"
            } finally {
                keepAliveBusy = false
            }
        }
    }

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_row_notify_bg),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        snackbarHostState = snackbarHostState,
        listState = listState,
        modifier = modifier,
    ) {
        if (!systemNotificationsEnabled) {
            item(key = "notify_system_blocked") {
                KiyoriHubSettingsSection(
                    title = "系统通知权限未开启",
                    footer = "系统已拦截本应用通知，回复提醒与前台保活状态栏将无法正常显示。",
                ) {
                    KiyoriHubSettingsRow(
                        title = "前往系统权限管理",
                        subtitle = "开启通知与电池后台白名单权限",
                        icon = Icons.Outlined.NotificationsOff,
                        tinted = false,
                        onClick = openSystemPermissions,
                    )
                }
            }
        }

        item(key = "notify_reply_group") {
            KiyoriHubSettingsSection(
                title = "回复通知",
                footer = if (!enableReplyNotification) {
                    stringResource(R.string.ki_display_notify_disabled_hint)
                } else {
                    null
                },
            ) {
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.enable_reply_notification),
                    subtitle = stringResource(R.string.enable_reply_notification_description),
                    checked = enableReplyNotification,
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferences.saveDisplaySettings(enableReplyNotification = enabled) }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.enable_reply_notification_sound),
                    subtitle = stringResource(R.string.enable_reply_notification_sound_description),
                    checked = enableReplyNotificationSound,
                    enabled = enableReplyNotification,
                    modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.NOTIFY_SOUND),
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferences.saveDisplaySettings(enableReplyNotificationSound = enabled) }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.enable_reply_notification_vibration),
                    subtitle = stringResource(R.string.enable_reply_notification_vibration_description),
                    checked = enableReplyNotificationVibration,
                    enabled = enableReplyNotification,
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferences.saveDisplaySettings(enableReplyNotificationVibration = enabled) }
                    },
                )
            }
        }

        item(key = "notify_background_group") {
            KiyoriHubSettingsSection(
                title = "后台与最近任务",
                footer = "后台保活需要常驻通知栏权限；部分厂商系统可能仍需在电池设置中允许无限制后台运行。",
            ) {
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.enable_background_keep_alive),
                    subtitle = stringResource(R.string.enable_background_keep_alive_description),
                    checked = enableBackgroundKeepAlive,
                    enabled = !keepAliveBusy,
                    modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.NOTIFY_KEEP_ALIVE),
                    onCheckedChange = ::applyKeepAlive,
                )
                if (!keepAliveRefreshError.isNullOrBlank()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AssistantInlineBanner(
                            message = keepAliveRefreshError.orEmpty(),
                            tone = KiyoriSemanticTone.ORANGE,
                        )
                        OutlinedButton(
                            enabled = !keepAliveBusy,
                            onClick = { applyKeepAlive(enableBackgroundKeepAlive) },
                            shape = KiyoriUiShapes.control,
                        ) {
                            androidx.compose.material3.Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("重试刷新服务")
                        }
                    }
                }
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.hide_runtime_task_view),
                    subtitle = stringResource(R.string.hide_runtime_task_view_description),
                    checked = hideRuntimeTaskView,
                    modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.NOTIFY_HIDE_RECENT),
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferences.saveDisplaySettings(hideRuntimeTaskView = enabled) }
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    }
}
