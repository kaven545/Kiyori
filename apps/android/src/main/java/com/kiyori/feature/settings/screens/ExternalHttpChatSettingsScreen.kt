package com.kiyori.feature.settings.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.kiyori.data.preferences.ExternalHttpApiPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.settings.components.AssistantInlineBanner
import com.kiyori.feature.settings.components.AssistantScopeBanner
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.integration.http.ExternalChatHttpNetworkInfo
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import com.kiyori.ui.components.settings.kiyoriSettingsSwitchColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExternalHttpChatSettingsScreen(onBackPressed: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val resourceConfiguration = LocalConfiguration.current
    val tokenResetMessage = stringResource(R.string.external_http_chat_token_reset)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settingsColors = LocalKiyoriSettingsColors.current
    val preferences = remember { ExternalHttpApiPreferences.getInstance(context) }

    val enabled by preferences.enabledFlow.collectAsState(initial = false)
    val savedPort by preferences.portFlow.collectAsState(initial = ExternalHttpApiPreferences.DEFAULT_PORT)
    val allowLanAccess by preferences.allowLanAccessFlow.collectAsState(initial = false)
    val intentIntegrationEnabled by preferences.intentIntegrationEnabledFlow.collectAsState(initial = false)
    val bearerToken by preferences.bearerTokenFlow.collectAsState(initial = "")
    val serviceState by AIForegroundService.externalHttpState.collectAsState()

    var portText by remember { mutableStateOf(savedPort.toString()) }
    LaunchedEffect(savedPort) {
        portText = savedPort.toString()
    }

    var bearerTokenText by remember { mutableStateOf(bearerToken) }
    var section by rememberSaveable { mutableIntStateOf(0) }
    var isTokenVisible by remember(section, bearerToken) { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, section, bearerToken) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) isTokenVisible = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var showResetTokenDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var resettingToken by remember { mutableStateOf(false) }
    var resetTokenFailed by remember { mutableStateOf(false) }
    LaunchedEffect(bearerToken) {
        if (bearerTokenText != bearerToken) {
            bearerTokenText = bearerToken
        }
    }

    // 默认网络切换（如 Wi-Fi 换网）不会改变已保存端口，必须由系统网络回调触发 IP 重新枚举。
    var networkGeneration by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val mainHandler = Handler(Looper.getMainLooper())
        val refreshNetwork = Runnable { networkGeneration++ }
        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun refresh() {
                mainHandler.post(refreshNetwork)
            }

            override fun onAvailable(network: Network) = refresh()
            override fun onLost(network: Network) = refresh()
            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) = refresh()
        }
        val registered = runCatching {
            connectivityManager?.registerDefaultNetworkCallback(callback)
            connectivityManager != null
        }.getOrDefault(false)
        onDispose {
            mainHandler.removeCallbacks(refreshNetwork)
            if (registered) {
                runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
            }
        }
    }
    val runningPort = serviceState.port?.takeIf { serviceState.isRunning }
    val addressPort = runningPort ?: savedPort
    val accessUrls = remember(addressPort, networkGeneration, allowLanAccess) {
        if (!allowLanAccess) return@remember emptyList<String>()
        ExternalChatHttpNetworkInfo.getLocalIpv4Addresses().map { ip ->
            "http://$ip:$addressPort"
        }
    }
    val sampleBaseUrl = "http://127.0.0.1:$addressPort"
    val webEntryUrl = "$sampleBaseUrl/"
    val webApiBaseUrl = "$sampleBaseUrl/api/"
    val exampleScripts = remember(sampleBaseUrl, bearerToken, isTokenVisible) {
        buildExternalHttpExampleScripts(
            baseUrl = sampleBaseUrl,
            token = bearerToken,
            revealToken = isTokenVisible,
        )
    }
    val syncCurl = exampleScripts.syncCurl
    val asyncCurl = exampleScripts.asyncCurl
    val healthCurl = exampleScripts.healthCurl
    val intentOverview = remember(context, resourceConfiguration) {
        localizedResources.getString(
            R.string.external_http_chat_intent_overview,
            EXTERNAL_CHAT_INTENT_ACTION,
            EXTERNAL_CHAT_RESULT_ACTION
        )
    }
    val intentAdbExample = exampleScripts.intentAdbExample
    val sectionContainerColor = settingsColors.cardBackground
    val exampleContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    val cardBorderColor = settingsColors.divider

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun copyText(text: String, label: String, successMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        if (android.os.Build.VERSION.SDK_INT >= 24 && (label == "external-http-bearer-token" ||
                (bearerToken.isNotBlank() && text.contains(bearerToken)))) {
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(clip)
        showMessage(successMessage)
    }

    // 持久化与服务重启共用一个动作锁，首次点击即锁定，失败保留输入草稿。
    fun runSettingAction(action: suspend () -> Unit) {
        if (saving || resettingToken) return
        saving = true
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                AppLogger.e("ExternalHttpChatSettings", "Settings action failed", error)
                showMessage(localizedResources.getString(R.string.kiyori_settings_operation_failed))
            } finally { saving = false }
        }
    }

    fun savePort() {
        val parsedPort = portText.toIntOrNull()
        if (parsedPort == null || !ExternalHttpApiPreferences.isValidPort(parsedPort)) {
            showMessage(localizedResources.getString(R.string.external_http_chat_invalid_port))
            return
        }
        runSettingAction {
            preferences.setPort(parsedPort)
            portText = parsedPort.toString()
            if (enabled) AIForegroundService.ensureRunningForExternalHttp(context)
            showMessage(localizedResources.getString(R.string.external_http_chat_port_saved))
        }
    }

    fun saveToken() {
        val tokenSnapshot = bearerTokenText.trim()
        bearerTokenText = tokenSnapshot
        if (tokenSnapshot.length < 6) {
            showMessage(localizedResources.getString(R.string.external_http_chat_token_length_error))
            return
        }
        runSettingAction {
            preferences.setBearerToken(tokenSnapshot)
            showMessage(localizedResources.getString(R.string.external_http_chat_token_saved))
        }
    }

    val dirty = portText != savedPort.toString() || bearerTokenText != bearerToken
    fun back() {
        if (saving || resettingToken) return
        if (dirty) showDiscard = true else onBackPressed()
    }
    BackHandler(enabled = LocalIsCurrentScreen.current && !showDiscard && !showResetTokenDialog, onBack = ::back)
    if (showDiscard) {
        KiyoriAlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.assistant_ws_draft)) },
            text = { Text(stringResource(R.string.assistant_ws_unsaved)) },
            confirmButton = {
                TextButton(onClick = { showDiscard = false; onBackPressed() }) {
                    Text(stringResource(R.string.assistant_ws_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.assistant_ws_stay)) }
            },
        )
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_lan_automation),
        onBack = ::back,
        snackbarHostState = snackbarHostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val statusTone = if (serviceState.isRunning) KiyoriSemanticTone.GREEN.resolveColors() else null
            androidx.compose.material3.Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.card,
                color = sectionContainerColor,
                border = BorderStroke(
                    width = 0.9.dp,
                    color = if (serviceState.isRunning && statusTone != null) {
                        statusTone.icon.copy(alpha = 0.4f)
                    } else {
                        cardBorderColor
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                statusTone?.icon ?: MaterialTheme.colorScheme.outlineVariant
                            )
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                runningPort != null -> stringResource(R.string.assistant_ws_running, runningPort)
                                serviceState.isRunning -> stringResource(R.string.external_http_chat_status_inconsistent)
                                else -> stringResource(R.string.external_http_chat_status_stopped)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.assistant_ws_configured, savedPort) +
                                if (dirty) " · " + stringResource(R.string.assistant_ws_draft) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (runningPort != null) {
                        IconButton(
                            onClick = {
                                copyText(
                                    text = if (allowLanAccess) accessUrls.firstOrNull() ?: sampleBaseUrl else sampleBaseUrl,
                                    label = "Kiyori HTTP URL",
                                    successMessage = localizedResources.getString(R.string.external_http_chat_web_url_copied)
                                )
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = stringResource(R.string.copy),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            val portDirty = portText != savedPort.toString()
            val tokenDirty = bearerTokenText != bearerToken
            AssistantSections(
                titles = listOf(
                    stringResource(R.string.assistant_ws_service) + if (portDirty) " •" else "",
                    stringResource(R.string.assistant_ws_auth) + if (tokenDirty) " •" else "",
                    stringResource(R.string.assistant_ws_addresses),
                    stringResource(R.string.assistant_ws_examples),
                ),
                selected = section,
            ) { section = it }
            if (section == 0) {
                SettingsCard(
                    title = stringResource(R.string.external_http_chat_enable),
                    subtitle = stringResource(R.string.external_http_chat_enable_desc),
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.ToggleOn, contentDescription = null)
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (enabled) {
                                stringResource(R.string.external_http_chat_service_enabled)
                            } else {
                                stringResource(R.string.external_http_chat_service_disabled)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Switch(
                            enabled = !saving && !resettingToken,
                            checked = enabled,
                            colors = kiyoriSettingsSwitchColors(),
                            onCheckedChange = { checked ->
                                runSettingAction {
                                    if (checked) {
                                        preferences.ensureBearerToken()
                                        preferences.setEnabled(true)
                                        AIForegroundService.ensureRunningForExternalHttp(context)
                                        showMessage(
                                            localizedResources.getString(R.string.external_http_chat_service_enabled)
                                        )
                                    } else {
                                        preferences.setEnabled(false)
                                        AIForegroundService.stopExternalHttp(context)
                                        showMessage(
                                            localizedResources.getString(R.string.external_http_chat_service_disabled)
                                        )
                                    }
                                }
                            }
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        thickness = 0.6.dp,
                        color = cardBorderColor
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.assistant_ws_lan),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = if (allowLanAccess) {
                                    stringResource(R.string.assistant_ws_lan_note)
                                } else {
                                    stringResource(R.string.assistant_ws_lan_off)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (allowLanAccess) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Switch(
                            enabled = !saving && !resettingToken,
                            checked = allowLanAccess,
                            colors = kiyoriSettingsSwitchColors(),
                            onCheckedChange = { allow ->
                                runSettingAction {
                                    preferences.setAllowLanAccess(allow)
                                    if (enabled) {
                                        AIForegroundService.ensureRunningForExternalHttp(context)
                                    }
                                    showMessage(
                                        localizedResources.getString(
                                            if (allow) R.string.assistant_ws_lan_enabled_notice
                                            else R.string.assistant_ws_lan_disabled_notice
                                        )
                                    )
                                }
                            }
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        thickness = 0.6.dp,
                        color = cardBorderColor
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.assistant_ws_broadcast),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = stringResource(R.string.assistant_ws_broadcast_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            enabled = !saving && !resettingToken,
                            checked = intentIntegrationEnabled,
                            colors = kiyoriSettingsSwitchColors(),
                            onCheckedChange = { allowIntent ->
                                runSettingAction {
                                    if (allowIntent) {
                                        preferences.ensureBearerToken()
                                    }
                                    preferences.setIntentIntegrationEnabled(allowIntent)
                                    showMessage(
                                        localizedResources.getString(
                                            if (allowIntent) R.string.assistant_ws_broadcast_enabled_notice
                                            else R.string.assistant_ws_broadcast_disabled_notice
                                        )
                                    )
                                }
                            }
                        )
                    }
                }

                SettingsCard(
                    title = stringResource(R.string.external_http_chat_port),
                    subtitle = stringResource(R.string.external_http_chat_port_desc),
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.Router, contentDescription = null)
                    }
                ) {
                    KiyoriOutlinedTextField(
                        enabled = !saving && !resettingToken,
                        value = portText,
                        onValueChange = { newValue ->
                            portText = newValue.filter { it.isDigit() }.take(5)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.external_http_chat_port)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(enabled = !saving && !resettingToken && portText != savedPort.toString(), onClick = ::savePort) {
                            Text(stringResource(R.string.external_http_chat_save_port))
                        }
                        if (enabled) {
                            TextButton(enabled = !saving && !resettingToken, onClick = { runSettingAction { AIForegroundService.ensureRunningForExternalHttp(context) } }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.external_http_chat_restart_service))
                            }
                        }
                    }
                }
                if (!serviceState.lastError.isNullOrBlank() && !serviceState.isRunning) {
                    AssistantInlineBanner(
                        message = stringResource(R.string.external_http_chat_status_error, serviceState.lastError.orEmpty()),
                        isError = true,
                    )
                }
            } else if (section == 1) {
                SettingsCard(
                    title = stringResource(R.string.external_http_chat_token),
                    subtitle = stringResource(R.string.external_http_chat_token_desc),
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.Key, contentDescription = null)
                    }
                ) {
                    KiyoriOutlinedTextField(
                        enabled = !saving && !resettingToken,
                        value = bearerTokenText,
                        onValueChange = { bearerTokenText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.external_http_chat_token)) },
                        singleLine = true,
                        visualTransformation =
                            if (isTokenVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                        trailingIcon = {
                            IconButton(onClick = { isTokenVisible = !isTokenVisible }) {
                                Icon(
                                    imageVector =
                                        if (isTokenVisible) {
                                            Icons.Default.VisibilityOff
                                        } else {
                                            Icons.Default.Visibility
                                        },
                                    contentDescription =
                                        stringResource(
                                            if (isTokenVisible) {
                                                R.string.external_http_chat_hide_token
                                            } else {
                                                R.string.external_http_chat_show_token
                                            }
                                        ),
                                )
                            }
                        },
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(enabled = !saving && !resettingToken && bearerTokenText.trim() != bearerToken, onClick = ::saveToken) {
                            Text(stringResource(R.string.external_http_chat_save_token))
                        }
                        TextButton(
                            enabled = bearerTokenText == bearerToken && !saving && !resettingToken,
                            onClick = {
                                if (bearerToken.isBlank()) {
                                    showMessage(
                                        localizedResources.getString(
                                            R.string.external_http_chat_token_not_generated
                                        )
                                    )
                                } else {
                                    copyText(
                                        text = bearerToken,
                                        label = "external-http-bearer-token",
                                        successMessage = localizedResources.getString(R.string.external_http_chat_token_copied)
                                    )
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.external_http_chat_copy_token))
                        }
                        TextButton(
                            enabled = !saving && !resettingToken,
                            onClick = { resetTokenFailed = false; showResetTokenDialog = true }
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.external_http_chat_reset_token))
                        }
                    }
                }
            } else if (section == 2) {
                SettingsCard(
                    title = stringResource(R.string.external_http_chat_web_title),
                    subtitle = stringResource(R.string.external_http_chat_web_desc),
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.Link, contentDescription = null)
                    }
                ) {
                    SelectionContainer {
                        Text(
                            text = webEntryUrl,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    Text(
                        text = stringResource(R.string.external_http_chat_web_note, webApiBaseUrl),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            copyText(
                                text = webEntryUrl,
                                label = "external-http-web-url",
                                successMessage = localizedResources.getString(R.string.external_http_chat_web_url_copied)
                            )
                        }
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.external_http_chat_copy_web_url))
                    }
                }
                if (!allowLanAccess) {
                    AssistantScopeBanner(
                        title = stringResource(R.string.assistant_ws_loopback),
                        subtitle = stringResource(R.string.assistant_ws_lan_off),
                        icon = Icons.Outlined.Lock,
                        iconTone = KiyoriSemanticTone.BLUE,
                        trailing = {
                            TextButton(onClick = { section = 0 }) {
                                Text(stringResource(R.string.assistant_ws_lan_enable_action))
                            }
                        },
                    )
                } else if (runningPort != null) {
                    SettingsCard(
                        title = stringResource(R.string.external_http_chat_access_urls),
                        subtitle = null,
                        containerColor = sectionContainerColor,
                        borderColor = cardBorderColor,
                        icon = {
                            Icon(Icons.Default.Link, contentDescription = null)
                        }
                    ) {
                        Text(
                            text = stringResource(
                                R.string.external_http_chat_bind_hint,
                                runningPort
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        if (accessUrls.isEmpty()) {
                            Text(
                                text = stringResource(R.string.external_http_chat_no_lan_ip),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            accessUrls.forEach { url ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    SelectionContainer(modifier = Modifier.weight(1f)) {
                                        Text(text = url, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    IconButton(
                                        onClick = {
                                            copyText(
                                                text = url,
                                                label = "external-http-lan-url",
                                                successMessage = localizedResources.getString(R.string.external_http_chat_web_url_copied),
                                            )
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = stringResource(R.string.copy),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                AssistantScopeBanner(
                    title = stringResource(if (isTokenVisible) R.string.external_http_chat_show_token else R.string.assistant_ws_auth),
                    subtitle = stringResource(R.string.assistant_ws_masked),
                    icon = if (isTokenVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    iconTone = if (isTokenVisible) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE,
                    trailing = {
                        TextButton(
                            enabled = bearerToken.isNotBlank(),
                            onClick = { isTokenVisible = !isTokenVisible },
                        ) {
                            Text(
                                stringResource(
                                    if (isTokenVisible) R.string.external_http_chat_hide_token
                                    else R.string.external_http_chat_show_token
                                )
                            )
                        }
                    },
                )
                SettingsCard(
                    title = stringResource(R.string.external_http_chat_sync_example),
                    subtitle = null,
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.Link, contentDescription = null)
                    }
                ) {
                    ExampleBlock(syncCurl, exampleContainerColor)
                    TextButton(
                        onClick = {
                            copyText(
                                text = syncCurl,
                                label = "external-http-sync-curl",
                                successMessage = localizedResources.getString(R.string.external_http_chat_example_copied)
                            )
                        }
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.external_http_chat_copy_example))
                    }
                }

                SettingsCard(
                    title = stringResource(R.string.external_http_chat_async_example),
                    subtitle = null,
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.Link, contentDescription = null)
                    }
                ) {
                    ExampleBlock(asyncCurl, exampleContainerColor)
                    TextButton(
                        onClick = {
                            copyText(
                                text = asyncCurl,
                                label = "external-http-async-curl",
                                successMessage = localizedResources.getString(R.string.external_http_chat_example_copied)
                            )
                        }
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.external_http_chat_copy_example))
                    }
                }

                SettingsCard(
                    title = stringResource(R.string.external_http_chat_health_example),
                    subtitle = null,
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.Link, contentDescription = null)
                    }
                ) {
                    ExampleBlock(healthCurl, exampleContainerColor)
                    TextButton(
                        onClick = {
                            copyText(
                                text = healthCurl,
                                label = "external-http-health-curl",
                                successMessage = localizedResources.getString(R.string.external_http_chat_example_copied)
                            )
                        }
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.external_http_chat_copy_example))
                    }
                }

                SettingsCard(
                    title = stringResource(R.string.external_http_chat_intent_title),
                    subtitle = stringResource(R.string.external_http_chat_intent_desc),
                    containerColor = sectionContainerColor,
                    borderColor = cardBorderColor,
                    icon = {
                        Icon(Icons.Default.Link, contentDescription = null)
                    }
                ) {
                    SelectionContainer {
                        Text(
                            text = intentOverview,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    ExampleBlock(intentAdbExample, exampleContainerColor)
                        TextButton(
                            onClick = {
                                copyText(
                                    text = intentAdbExample,
                                    label = "external-intent-chat-adb",
                                    successMessage = localizedResources.getString(R.string.external_http_chat_example_copied)
                                )
                            }
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.external_http_chat_copy_example))
                        }
                }
            }
        }
    }

    if (showResetTokenDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!resettingToken) showResetTokenDialog = false },
            title = { Text(stringResource(R.string.external_http_chat_reset_token_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.external_http_chat_reset_token_message))
                    if (resetTokenFailed) Text(stringResource(R.string.kiyori_settings_operation_failed), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !saving && !resettingToken,
                    onClick = {
                        resettingToken = true
                        resetTokenFailed = false
                        scope.launch {
                            try {
                                val newToken = preferences.resetBearerToken()
                                bearerTokenText = newToken
                                copyText(
                                    text = newToken,
                                    label = "external-http-bearer-token",
                                    successMessage =
                                        tokenResetMessage,
                                )
                                showResetTokenDialog = false
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                AppLogger.e("ExternalHttpChatSettings", "Token reset failed", error)
                                resetTokenFailed = true
                            } finally {
                                resettingToken = false
                            }
                        }
                    },
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                ) {
                    Text(stringResource(R.string.external_http_chat_reset_token))
                }
            },
            dismissButton = {
                TextButton(enabled = !resettingToken, onClick = { showResetTokenDialog = false }) {
                    Text(stringResource(R.string.cancel_action))
                }
            },
        )
    }
}

private const val EXTERNAL_CHAT_INTENT_ACTION = "com.kiyori.EXTERNAL_CHAT"
private const val EXTERNAL_CHAT_RESULT_ACTION = "com.kiyori.EXTERNAL_CHAT_RESULT"

internal data class ExternalHttpExampleScripts(
    val syncCurl: String,
    val asyncCurl: String,
    val healthCurl: String,
    val intentAdbExample: String,
)

/** 示例中的令牌只在用户主动显示凭据时呈现，防止隐藏状态仍从示例区泄漏。 */
internal fun maskExternalHttpToken(token: String, revealToken: Boolean): String =
    if (revealToken && token.isNotBlank()) token else "<bearer-token>"

internal fun buildExternalHttpExampleScripts(
    baseUrl: String,
    token: String,
    revealToken: Boolean,
): ExternalHttpExampleScripts {
    val shownToken = maskExternalHttpToken(token, revealToken)
    val syncCurl = """
curl -X POST "$baseUrl/api/external-chat" \
  -H "Authorization: Bearer $shownToken" \
  -H "Content-Type: application/json; charset=utf-8" \
  -d '{"message":"你好","response_mode":"sync","show_floating":true,"initial_mode":"WINDOW","return_tool_status":false}'
    """.trimIndent()
    val asyncCurl = """
curl -X POST "$baseUrl/api/external-chat" \
  -H "Authorization: Bearer $shownToken" \
  -H "Content-Type: application/json; charset=utf-8" \
  -d '{"message":"你好","response_mode":"async_callback","callback_url":"http://YOUR_PC:8080/callback"}'
    """.trimIndent()
    val healthCurl = "curl -H \"Authorization: Bearer $shownToken\" \"$baseUrl/api/health\""
    val intentAdbExample = """
adb shell am broadcast \
  -a $EXTERNAL_CHAT_INTENT_ACTION \
  --es auth_token "$shownToken" \
  --es request_id "req-001" \
  --es message "你好" \
  --ez show_floating true \
  --ez return_tool_status false \
  --es initial_mode "WINDOW" \
  --es reply_package "YOUR.APP.PACKAGE"
    """.trimIndent()
    return ExternalHttpExampleScripts(syncCurl, asyncCurl, healthCurl, intentAdbExample)
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String?,
    containerColor: Color,
    borderColor: Color,
    icon: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.primary
                ) {
                    icon()
                }
                Column {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            HorizontalDivider()
            content()
        }
    }
}

@Composable
private fun ExampleBlock(
    text: String,
    containerColor: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        SelectionContainer {
            Text(
                text = text,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
