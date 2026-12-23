package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.accounts.AttemptState
import com.kiyori.capability.accounts.ChatGptEligibilityMode
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.DeepSeekApiConfigSummary
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.capability.accounts.ProviderConnectionOverview
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.launch

@Composable
internal fun KiyoriAiCloudServicesSectionHeader() {
    val colors = LocalKiyoriSettingsColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = stringResource(R.string.kiyori_account_group_ai_cloud),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.primaryText,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.kiyori_account_group_ai_cloud_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
    }
}

@Composable
internal fun KiyoriGoogleAccountSummaryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.google.collectAsStateWithLifecycle()
    val (statusText, statusStyle) = resolveGoogleStatus(overview)
    val subtitle = overview.activeRegistration?.maskedIdentity
        ?: if (!overview.hostAvailable) stringResource(R.string.kiyori_account_gms_unavailable)
        else stringResource(R.string.kiyori_account_provider_google_desc)

    KiyoriConnectedAccountSummaryCard(
        title = stringResource(R.string.kiyori_account_provider_google),
        subtitle = subtitle,
        statusText = statusText,
        statusStyle = statusStyle,
        icon = Icons.Outlined.AccountCircle,
        iconTone = KiyoriSemanticTone.BLUE,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
internal fun KiyoriChatGptAccountSummaryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val assembly = remember(context) { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val managedOverview by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val managedRec = managedOverview.active
    val (planStatusText, planStatusStyle) = resolveChatGptStatus(overview)
    val active = overview.activeRegistration
    val hasPlan = active?.hasInferenceGrant == true
    val hasManaged = managedOverview.isConnected

    val (statusText, statusStyle) = when {
        hasPlan && hasManaged -> "已连接 2 种方式" to AccountBadgeStyle.SUCCESS
        hasManaged && !hasPlan -> "Codex 官方登录" to AccountBadgeStyle.SUCCESS
        else -> planStatusText to planStatusStyle
    }
    val subtitle = when {
        hasPlan && hasManaged -> listOfNotNull(
            active?.workspaceLabel ?: active?.maskedIdentity,
            managedRec?.workspaceName ?: managedRec?.displayLabel,
        ).distinct().joinToString(" · ").ifBlank { "套餐授权与 Codex 官方登录均已连接" }
        hasPlan -> when {
            active != null && !active.workspaceLabel.isNullOrBlank() ->
                "${active.maskedIdentity ?: active.displayLabel} · ${active.workspaceLabel}"
            active != null -> active.maskedIdentity ?: active.displayLabel
            else -> stringResource(R.string.kiyori_account_provider_chatgpt_desc)
        }
        hasManaged -> managedRec?.workspaceName ?: managedRec?.displayLabel ?: "Codex 官方登录"
        else -> stringResource(R.string.kiyori_account_provider_chatgpt_desc)
    }

    KiyoriConnectedAccountSummaryCard(
        title = stringResource(R.string.kiyori_account_provider_chatgpt),
        subtitle = subtitle,
        statusText = statusText,
        statusStyle = statusStyle,
        icon = Icons.Outlined.AutoAwesome,
        iconTone = KiyoriSemanticTone.GREEN,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
internal fun KiyoriDeepSeekAccountSummaryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.deepSeek.collectAsStateWithLifecycle()
    LaunchedEffect(directory) {
        val configs = runCatching { directory.deepSeekApiProjection.listConfigs() }.getOrDefault(emptyList())
        directory.deepSeekBridge.updateApiConfigCount(configs.size)
    }
    val (statusText, statusStyle) = resolveDeepSeekStatus(overview)
    val subtitle = overview.activeRegistration?.maskedIdentity
        ?: stringResource(R.string.kiyori_account_provider_deepseek_desc)

    KiyoriConnectedAccountSummaryCard(
        title = stringResource(R.string.kiyori_account_provider_deepseek),
        subtitle = subtitle,
        statusText = statusText,
        statusStyle = statusStyle,
        icon = Icons.Outlined.Hub,
        iconTone = KiyoriSemanticTone.CYAN,
        onClick = onClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GoogleAccountDetailPage(
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.google.collectAsStateWithLifecycle()
    val active = overview.activeRegistration
    val (statusText, statusStyle) = resolveGoogleStatus(overview)
    var confirmSignOut by remember { mutableStateOf(false) }

    if (confirmSignOut && active != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_account_logout),
            message = stringResource(R.string.kiyori_account_detail_remove_confirm),
            onConfirm = {
                confirmSignOut = false
                scope.launch { directory.googleOwner.disconnect(context, active.connectionId) }
            },
            onDismiss = { confirmSignOut = false },
        )
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_provider_google),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "google_hero") {
            ConnectedAccountDetailHero(
                icon = Icons.Outlined.AccountCircle,
                iconTone = KiyoriSemanticTone.BLUE,
                title = active?.displayLabel ?: stringResource(R.string.kiyori_account_provider_google),
                subtitle = active?.maskedIdentity
                    ?: if (!overview.hostAvailable) stringResource(R.string.kiyori_account_gms_unavailable)
                    else stringResource(R.string.kiyori_account_provider_google_desc),
                statusText = statusText,
                statusStyle = statusStyle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        item(key = "google_actions") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_actions_title),
                description = "",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val activity = LocalActivity.current
                    Button(
                        onClick = { activity?.let { scope.launch { directory.googleOwner.signIn(it) } } },
                        enabled = activity != null && overview.hostAvailable && directory.googleOwner.isConfigured && !overview.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.kiyori_account_provider_google_sign_in))
                    }
                    if (!directory.googleOwner.isConfigured) LoginNotice(R.string.account_google_config)
                    if (overview.attempt == AttemptState.ERROR) LoginNotice(when (overview.attemptMessageCode) {
                        "NO_CREDENTIAL" -> R.string.account_no_google
                        "CLEAR_FAILED" -> R.string.account_clear_failed
                        else -> R.string.account_login_failed
                    })
                    if (!overview.hostAvailable) {
                        Text(
                            text = stringResource(R.string.kiyori_account_gms_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (active != null) {
                        OutlinedButton(
                            onClick = { confirmSignOut = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.kiyori_account_logout),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "google_about") {
            KiyoriAccountLocalNoteCard()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatGptAccountDetailPage(
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val assembly = remember(context) { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val managedOverview by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val managedRec = managedOverview.active
    val codexPreset by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()
    val active = overview.activeRegistration
    val (statusText, statusStyle) = resolveChatGptStatus(overview)
    var confirmManagedSignOut by remember { mutableStateOf(false) }
    if (confirmManagedSignOut) {
        KiyoriConfirmDialog(
            title = "退出 Codex 官方登录？",
            message = "退出后，依赖该官方登录的旧 Codex 线程将无法继续续聊（本地聊天记录保留），原生图片生成将自动关闭。ChatGPT 套餐授权不受影响。",
            onConfirm = {
                confirmManagedSignOut = false
                scope.launch(Dispatchers.IO) { assembly.managedCodexOwner.logout() }
            },
            onDismiss = { confirmManagedSignOut = false },
        )
    }
    var catalogCount by remember(active?.connectionId, active?.grantEpoch) {
        mutableStateOf(active?.let { registration ->
            directory.cachedCatalog(registration.connectionId)?.takeIf {
                registration.hasInferenceGrant && it.grantEpoch == registration.grantEpoch &&
                    !it.isExpired(System.currentTimeMillis())
            }?.models?.size
        })
    }
    var catalogError by remember(active?.connectionId, active?.grantEpoch) { mutableStateOf(false) }
    var loadingCatalog by remember(active?.connectionId, active?.grantEpoch) { mutableStateOf(false) }
    var browserFailed by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf<ConnectionId?>(null) }
    confirmSignOut?.let { target ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_account_logout),
            message = "退出后，使用这个套餐授权的对话将无法继续。配套组件中的官方登录需在 Codex引擎连接中单独退出。",
            onConfirm = {
                confirmSignOut = null
                scope.launch(Dispatchers.IO) { directory.signOut(ConnectionProvider.CHATGPT, target) }
            },
            onDismiss = { confirmSignOut = null },
        )
    }
    var managing by remember(active?.connectionId, active?.grantEpoch) { mutableStateOf(false) }
    var renew by remember(active?.connectionId, active?.grantEpoch) { mutableStateOf(false) }
    val openInAppBrowser = com.kiyori.app.ai.navigation.LocalOpenUrlInBrowser.current
    val preferInAppBrowser = remember(context) {
        com.kiyori.platform.engines.HostCodexProxyRelay.isEmbeddedProxyPreferredForBrowser(context)
    }
    var useSystemBrowser by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(!preferInAppBrowser) }
    val proxyRouteSummary = remember(context) {
        com.kiyori.platform.engines.HostCodexProxyRelay.currentProxySummary(context)
    }
    fun launchUrl(url: String, forceExternal: Boolean = false) {
        if (!forceExternal && !useSystemBrowser && openInAppBrowser != null) {
            openInAppBrowser(url)
        } else {
            context.applicationContext.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
    fun connect(id: ConnectionId?, forceExternal: Boolean = false) {
        browserFailed = false
        directory.chatGptOwner.connect(id) { url ->
            launchUrl(url, forceExternal = forceExternal)
        }
    }
    if (renew && active != null) KiyoriConfirmDialog(
        title = stringResource(R.string.account_reconnect),
        message = stringResource(R.string.codex_retry_auth),
        onConfirm = {
            renew = false
            connect(active.connectionId)
        },
        onDismiss = { renew = false },
    )
    var confirmRemoveId by remember { mutableStateOf<ConnectionId?>(null) }

    confirmRemoveId?.let { targetId ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_account_detail_remove_device),
            message = stringResource(R.string.kiyori_account_detail_remove_confirm),
            onConfirm = {
                confirmRemoveId = null
                scope.launch(Dispatchers.IO) { directory.removeFromDevice(ConnectionProvider.CHATGPT, targetId) }
            },
            onDismiss = { confirmRemoveId = null },
        )
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_provider_chatgpt),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "chatgpt_hero") {
            ConnectedAccountDetailHero(
                icon = Icons.Outlined.AutoAwesome,
                iconTone = KiyoriSemanticTone.GREEN,
                title = active?.workspaceLabel ?: stringResource(R.string.kiyori_account_provider_chatgpt),
                subtitle = active?.let { reg ->
                    reg.maskedIdentity ?: reg.displayLabel
                } ?: stringResource(R.string.kiyori_account_provider_chatgpt_desc),
                statusText = statusText,
                statusStyle = statusStyle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                catalogCount?.let { count ->
                    Text(
                        text = stringResource(R.string.kiyori_account_detail_model_count, count),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKiyoriSettingsColors.current.secondaryText,
                    )
                }
                active?.lastReportedUsageSummary?.let { usage ->
                    Text(
                        text = usage,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKiyoriSettingsColors.current.secondaryText,
                    )
                }
            }
        }
        val others = overview.registrations.filter { it.connectionId != active?.connectionId }
        if (others.isNotEmpty() && !overview.busy && !loadingCatalog) {
            item(key = "chatgpt_registrations") {
                KiyoriSettingsGroupSection(title = stringResource(R.string.codex_other_accounts), description = "") {
                    others.forEachIndexed { idx, reg ->
                        KiyoriSettingsRow(
                            title = reg.workspaceLabel ?: reg.displayLabel,
                            description = reg.maskedIdentity.orEmpty(),
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            icon = Icons.Outlined.VerifiedUser,
                            iconTone = KiyoriSemanticTone.BLUE,
                            value = stringResource(when {
                                reg.hasInferenceGrant -> R.string.kiyori_account_status_plan_granted
                                reg.grant == GrantState.IDENTITY_ONLY -> R.string.kiyori_account_status_identity_only
                                else -> R.string.kiyori_account_connection_status_reauth
                            }),
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    directory.selectActiveRegistration(ConnectionProvider.CHATGPT, reg.connectionId)
                                }
                            },
                        )
                        if (idx != others.lastIndex) KiyoriSettingsDivider()
                    }
                }
            }
        }
        item(key = "chatgpt_actions") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_actions_title),
                description = "",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val canAuthorize = overview.eligibilityMode == ChatGptEligibilityMode.LOCAL_PERSONAL_OR_OSS
                    if (!canAuthorize) LoginNotice(R.string.kiyori_account_status_unsupported_build)
                    if (active == null && !overview.busy && canAuthorize) {
                        Text("先在浏览器授权 ChatGPT 套餐，再返回 Kiyori 选择模型。原生绘图需在 Codex引擎连接中另行开启。",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    if (browserFailed) LoginNotice(R.string.account_no_browser)
                    if (overview.busy || loadingCatalog) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (overview.busy) {
                        if (overview.attempt == AttemptState.WAITING_BROWSER) {
                            if (active != null) Text(
                                stringResource(if (overview.attemptMessageCode == "REAUTHORIZE")
                                    R.string.codex_renew else R.string.codex_new_auth),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val deadline = directory.chatGptOwner.deadlineMillis
                            fun remaining() = ((deadline - System.currentTimeMillis() + 999) / 1000).coerceIn(0, 180)
                            var seconds by remember(deadline) { mutableStateOf(remaining()) }
                            LaunchedEffect(deadline) {
                                while (seconds > 0) {
                                    delay(1000)
                                    seconds = remaining()
                                }
                            }
                            Text(stringResource(R.string.account_await, seconds))
                        } else {
                            Text(stringResource(R.string.kiyori_account_connection_status_verifying))
                        }
                        if (active != null) Text(stringResource(R.string.codex_cancel_note),
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = directory.chatGptOwner::cancelActiveAttempt, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.codex_cancel_auth))
                        }
                    } else if (canAuthorize && active?.hasInferenceGrant != true) {
                        Button(
                            onClick = { connect(active?.connectionId) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(if (active == null) R.string.kiyori_account_provider_chatgpt_sign_in
                                else R.string.account_reconnect))
                        }
                    }
                    if (overview.attempt == AttemptState.ERROR) LoginNotice(when (overview.attemptMessageCode) {
                        "TIMEOUT" -> R.string.account_timeout
                        "BROWSER_MISSING" -> R.string.account_no_browser
                        else -> R.string.account_login_failed
                    })
                    if (!overview.busy && active != null && active.hasInferenceGrant) {
                        Text(stringResource(R.string.codex_access_ok), style = MaterialTheme.typography.bodySmall)
                        Button(
                            enabled = !loadingCatalog,
                            onClick = {
                                scope.launch {
                                    loadingCatalog = true
                                    try {
                                        val result = withContext(Dispatchers.IO) {
                                            directory.chatGptOwner.refreshCatalog(active.connectionId)
                                        }
                                        val current = directory.chatGpt.value.activeRegistration
                                        if (current?.connectionId == active.connectionId && current.grantEpoch == active.grantEpoch) {
                                            val fetched = result.getOrNull()?.takeIf {
                                                it.connectionId == active.connectionId && it.grantEpoch == active.grantEpoch
                                            }
                                            catalogCount = fetched?.models?.size
                                            catalogError = fetched?.models.isNullOrEmpty()
                                        }
                                    } finally {
                                        loadingCatalog = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.kiyori_account_detail_refresh_models),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                    Text(
                        text = proxyRouteSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (openInAppBrowser != null && !overview.busy) {
                        androidx.compose.foundation.layout.FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(false to "内置浏览器", true to "系统浏览器").forEach { (system, label) ->
                                androidx.compose.material3.FilterChip(
                                    selected = useSystemBrowser == system,
                                    onClick = { useSystemBrowser = system; browserFailed = false },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                    if (active != null && !overview.busy) {
                        OutlinedButton(
                            onClick = {
                                browserFailed = runCatching { launchUrl("https://chatgpt.com/settings/usage") }.isFailure
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.kiyori_account_detail_usage_portal), Modifier.padding(start = 8.dp))
                        }
                    }
                    if (!overview.busy && !loadingCatalog && active != null) {
                        if (canAuthorize) OutlinedButton(onClick = { connect(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.account_add_workspace))
                        }
                        TextButton(onClick = { managing = !managing }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(if (managing) R.string.cancel else R.string.kiyori_account_provider_manage_account))
                        }
                        if (managing) Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (canAuthorize && active.hasInferenceGrant) {
                                OutlinedButton(onClick = { renew = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.account_reconnect))
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    confirmSignOut = active.connectionId
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.kiyori_account_logout), modifier = Modifier.padding(start = 6.dp))
                            }
                            OutlinedButton(
                                onClick = { confirmRemoveId = active.connectionId },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.kiyori_account_detail_remove_device), modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                    if (catalogError) LoginNotice(R.string.account_catalog_failed)
                }
            }
        }
        item(key = "chatgpt_codex_official") {
            KiyoriSettingsGroupSection(
                title = "Codex 官方登录（设备码）",
                description = "Codex 新对话默认使用官方登录；凭据仅由配套组件隔离保管，支持官方模型目录、联网搜索与原生绘图。",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val hasPlan = active?.hasInferenceGrant == true
                    val hasManaged = managedOverview.isConnected
                    if (hasPlan && hasManaged && managedRec != null) {
                        Text(
                            text = "已同时连接旧版套餐与 Codex 官方登录。新建 Codex 对话默认使用官方登录；历史套餐线程保持兼容不受影响，同一工作区共享额度不会重复叠加。",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalKiyoriSettingsColors.current.secondaryText,
                        )
                    }

                    if (managedOverview.isBusy) {
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    managedOverview.pendingUserCode?.let { userCode ->
                        Text(
                            text = "请在本人设备打开官方授权页并输入下方一次性授权码（请勿分享）：",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Text(
                                    text = userCode,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    val clip = android.content.ClipData.newPlainText("Codex Device Code", userCode).apply {
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                            description.extras = android.os.PersistableBundle().apply {
                                                putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                                            }
                                        }
                                    }
                                    cm?.setPrimaryClip(clip)
                                    android.widget.Toast.makeText(context, "已复制授权码", android.widget.Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("复制授权码") }
                            Button(
                                onClick = {
                                    browserFailed = runCatching {
                                        launchUrl(com.kiyori.runtime.engines.codex.ManagedCodexLogin.DEVICE_URL, forceExternal = true)
                                    }.isFailure
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("打开授权页") }
                        }
                        OutlinedButton(
                            onClick = { assembly.managedCodexOwner.cancelActiveAttempt() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("取消本次登录") }
                    }

                    if (managedOverview.isConnected && managedRec != null) {
                        Text(
                            text = listOfNotNull(
                                "已连接",
                                managedRec.workspaceName,
                                managedRec.displayLabel,
                            ).distinct().joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        val limits = managedOverview.rateLimits
                        if (limits != null) {
                            val nowWall = System.currentTimeMillis()
                            val quotaKey = com.kiyori.capability.engines.QuotaKey(
                                runtimeId = com.kiyori.capability.engines.RuntimeId.COMPANION_CODEX.value,
                                fundingKind = "codex_managed",
                                opaqueAccountRef = managedRec.partitionId,
                                grantEpoch = managedRec.grantEpoch,
                                restoreGeneration = "active",
                                billingWorkspaceRef = managedRec.workspaceName,
                            )
                            val records = buildList {
                                limits.primary?.let { w ->
                                    add(
                                        com.kiyori.integration.ai.accounts.QuotaSourceRecord(
                                            quotaKey = quotaKey,
                                            sourceLabel = "Codex 官方登录",
                                            workspaceLabel = managedRec.workspaceName,
                                            serverSubjectRef = null,
                                            serverPoolId = null,
                                            windowId = com.kiyori.feature.chat.components.ChatStatisticsFormatter.formatQuotaWindowTitle(
                                                w.windowDurationMins,
                                                isPrimary = true,
                                            ),
                                            usedPercent = w.usedPercent?.toInt(),
                                            resetsAtEpochSeconds = w.resetsAtEpochSeconds,
                                            observedAtMillis = nowWall,
                                        ),
                                    )
                                }
                                limits.secondary?.let { w ->
                                    add(
                                        com.kiyori.integration.ai.accounts.QuotaSourceRecord(
                                            quotaKey = quotaKey,
                                            sourceLabel = "Codex 官方登录",
                                            workspaceLabel = managedRec.workspaceName,
                                            serverSubjectRef = null,
                                            serverPoolId = null,
                                            windowId = com.kiyori.feature.chat.components.ChatStatisticsFormatter.formatQuotaWindowTitle(
                                                w.windowDurationMins,
                                                isPrimary = false,
                                            ),
                                            usedPercent = w.usedPercent?.toInt(),
                                            resetsAtEpochSeconds = w.resetsAtEpochSeconds,
                                            observedAtMillis = nowWall,
                                        ),
                                    )
                                }
                            }
                            val groups = com.kiyori.integration.ai.accounts.UsagePresentationBuilder.build(records)
                            val quotaLine = when (limits.ordinaryUsageAllowed) {
                                true -> "常规额度：正常"
                                false -> "常规额度：已达限额"
                                null -> "常规额度：待刷新"
                            }
                            val windowTexts = groups.mapNotNull { g ->
                                val label = g.windowId ?: return@mapNotNull null
                                val remStr = g.remainingPercent?.let {
                                    com.kiyori.feature.chat.components.ChatStatisticsFormatter.formatQuotaPercent(it.toDouble())
                                } ?: "暂无额度信息"
                                "$label 剩 $remStr"
                            }
                            val credits = when {
                                limits.creditsUnlimited || limits.creditsBalance.equals("unlimited", ignoreCase = true) -> "额外额度：无限"
                                !limits.creditsBalance.isNullOrBlank() -> "余额：${limits.creditsBalance}"
                                else -> null
                            }
                            Text(
                                text = (listOf(quotaLine) + windowTexts + listOfNotNull(credits)).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (limits.ordinaryUsageAllowed == false) MaterialTheme.colorScheme.error
                                else LocalKiyoriSettingsColors.current.secondaryText,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                enabled = !managedOverview.isBusy,
                                onClick = {
                                    scope.launch(Dispatchers.IO) { assembly.managedCodexOwner.checkConnection() }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("检查连接与额度") }
                            OutlinedButton(
                                enabled = !managedOverview.isBusy,
                                onClick = { confirmManagedSignOut = true },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("退出此连接") }
                        }
                    } else if (managedOverview.pendingUserCode == null) {
                        Button(
                            enabled = !managedOverview.isBusy,
                            onClick = { assembly.managedCodexOwner.startDeviceCodeLogin() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("获取设备码并登录 Codex") }
                    }

                    managedOverview.attemptErrorCode?.let { errCode ->
                        val msg = when (errCode) {
                            "CODEX_RUNTIME_BUSY" -> "Codex 当前有任务正在运行，请稍后重试。"
                            "CODEX_UPDATE_REQUIRED" -> "当前配套组件不支持官方登录，请先更新同签名配套组件。"
                            "CODEX_MANAGED_SIGN_IN_REQUIRED" -> "官方登录已失效，请重新获取设备码登录。"
                            "CODEX_LOGIN_TIMEOUT" -> "设备码授权超时，请重新获取。"
                            "USER_CANCELLED", "CODEX_LOGIN_CANCELLED" -> "已取消本次登录。"
                            "REMOTE_LOGOUT_UNCONFIRMED" -> "本机已停用，远端退出待确认。"
                            else -> "操作未完成（$errCode），请检查配套组件与网络后重试。"
                        }
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        item(key = "chatgpt_about") {
            KiyoriAccountLocalNoteCard()
        }
    }
}

@Composable
internal fun DeepSeekAccountDetailPage(
    onOpenModelConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.deepSeek.collectAsStateWithLifecycle()
    val (statusText, statusStyle) = resolveDeepSeekStatus(overview)
    var apiConfigs by remember { mutableStateOf<List<DeepSeekApiConfigSummary>>(emptyList()) }
    val host = directory.deepSeekBridge
    var launchUrl by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    fun perform(action: suspend () -> Unit) {
        if (pending) return
        pending = true
        failed = false
        scope.launch {
            try {
                action()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
                host.syncSnapshot()
            } finally {
                pending = false
            }
        }
    }

    LaunchedEffect(overview.hostAvailable, overview.busy, pending) {
        if (pending || !overview.hostAvailable) return@LaunchedEffect
        while (host.overview.value.hostAvailable) {
            val authorizing = host.overview.value.busy
            delay(if (authorizing) 1200 else 2500)
            if ((if (authorizing) host.syncSnapshot() else host.checkPairing()).isFailure) {
                failed = true
                break
            }
        }
    }
    if (confirmLogout) KiyoriConfirmDialog(
        title = stringResource(R.string.kiyori_account_logout),
        message = stringResource(R.string.account_dsh_logout),
        onConfirm = {
            confirmLogout = false
            perform { host.signOut().getOrThrow() }
        },
        onDismiss = { confirmLogout = false },
    )

    LaunchedEffect(directory) {
        apiConfigs = runCatching { directory.deepSeekApiProjection.listConfigs() }.getOrDefault(emptyList())
        directory.deepSeekBridge.updateApiConfigCount(apiConfigs.size)
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_provider_deepseek),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "deepseek_hero") {
            ConnectedAccountDetailHero(
                icon = Icons.Outlined.Hub,
                iconTone = KiyoriSemanticTone.CYAN,
                title = stringResource(R.string.kiyori_account_provider_deepseek),
                subtitle = stringResource(R.string.kiyori_account_provider_deepseek_desc),
                statusText = statusText,
                statusStyle = statusStyle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        item(key = "deepseek_host_section") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_deepseek_host_section),
                description = "",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!overview.hostAvailable) {
                        Text(stringResource(R.string.account_dsh_pair_hint), style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            value = launchUrl,
                            onValueChange = { if (it.length <= 640) launchUrl = it },
                            enabled = !pending,
                            supportingText = { Text("仅使用本机 dsh web 的完整链接，包含令牌，请勿分享。") },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.account_dsh_url)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        )
                        Button(
                            enabled = !pending && launchUrl.isNotBlank(),
                            onClick = {
                                val url = launchUrl.trim()
                                perform {
                                    host.pair(url).getOrThrow()
                                    launchUrl = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.account_dsh_pair)) }
                    } else {
                        overview.activeRegistration?.maskedIdentity?.let { Text(it) }
                        if (overview.busy) {
                            OutlinedButton(enabled = !pending, onClick = { perform { host.cancelSignIn().getOrThrow() } }) {
                                Text(stringResource(R.string.cancel))
                            }
                        } else if (overview.activeRegistration?.hasInferenceGrant != true) {
                            Button(
                                enabled = !pending,
                                onClick = {
                                    perform {
                                        val url = host.startLocalSignIn(
                                            com.ai.assistance.operit.BuildConfig.VERSION_NAME,
                                            java.util.Locale.getDefault().toLanguageTag(),
                                        ).getOrThrow()
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                                        } catch (e: Exception) {
                                            host.cancelSignIn()
                                            throw e
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.kiyori_account_provider_deepseek_sign_in)) }
                        }
                        if (!overview.busy) {
                            OutlinedButton(enabled = !pending, onClick = { perform { host.syncSnapshot().getOrThrow() } }) {
                                Text(stringResource(R.string.refresh))
                            }
                            if (overview.activeRegistration != null) {
                                OutlinedButton(enabled = !pending, onClick = { confirmLogout = true }) {
                                    Text(stringResource(R.string.kiyori_account_logout))
                                }
                            }
                            OutlinedButton(enabled = !pending, onClick = { perform { host.disconnectHost() } }) {
                                Text(stringResource(R.string.account_dsh_disconnect))
                            }
                        }
                    }
                    if (pending) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed || overview.attempt == AttemptState.ERROR) LoginNotice(R.string.account_dsh_failed)
                }
            }
        }
        item(key = "deepseek_api_section") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_deepseek_api_section),
                description = "",
            ) {
                if (apiConfigs.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.kiyori_account_detail_deepseek_api_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalKiyoriSettingsColors.current.secondaryText,
                        )
                        FilledTonalButton(
                            onClick = onOpenModelConfig,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.kiyori_account_provider_manage_api_keys),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                } else {
                    apiConfigs.forEachIndexed { idx, config ->
                        KiyoriSettingsRow(
                            title = config.name,
                            description = config.endpoint,
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            icon = Icons.Outlined.Key,
                            iconTone = if (config.isOfficialEndpoint) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                            value = config.modelNames.firstOrNull(),
                            onClick = onOpenModelConfig,
                        )
                        if (idx != apiConfigs.lastIndex) KiyoriSettingsDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun KiyoriAccountLocalNoteCard() {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudQueue,
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.kiyori_account_detail_local_note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }
    }
}

@Composable
private fun resolveGoogleStatus(overview: ProviderConnectionOverview): Pair<String, AccountBadgeStyle> {
    if (!overview.hostAvailable) {
        return stringResource(R.string.kiyori_account_status_component_required) to AccountBadgeStyle.WARNING
    }
    if (overview.health == HealthState.UNKNOWN && overview.activeRegistration == null) {
        return stringResource(R.string.kiyori_account_status_unsupported_build) to AccountBadgeStyle.WARNING
    }
    if (overview.attempt == AttemptState.WAITING_BROWSER || overview.attempt == AttemptState.VERIFYING) {
        return stringResource(R.string.kiyori_account_connection_status_verifying) to AccountBadgeStyle.BRAND
    }
    val active = overview.activeRegistration
    return when {
        active == null -> stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
        active.identity == IdentityState.REAUTH_REQUIRED ->
            stringResource(R.string.kiyori_account_connection_status_reauth) to AccountBadgeStyle.WARNING
        active.health == HealthState.OFFLINE ->
            stringResource(R.string.kiyori_account_status_offline_cached) to AccountBadgeStyle.WARNING
        else -> stringResource(R.string.kiyori_account_connection_status_connected) to AccountBadgeStyle.SUCCESS
    }
}

@Composable
private fun resolveChatGptStatus(overview: ProviderConnectionOverview): Pair<String, AccountBadgeStyle> {
    if (overview.eligibilityMode != ChatGptEligibilityMode.LOCAL_PERSONAL_OR_OSS) {
        return stringResource(R.string.kiyori_account_status_unsupported_build) to AccountBadgeStyle.NEUTRAL
    }
    if (overview.activeRegistration == null && overview.attempt == AttemptState.WAITING_BROWSER) {
        return stringResource(R.string.kiyori_account_connection_status_waiting_browser) to AccountBadgeStyle.BRAND
    }
    if (overview.activeRegistration == null && overview.busy) {
        return stringResource(R.string.kiyori_account_connection_status_verifying) to AccountBadgeStyle.BRAND
    }
    val active = overview.activeRegistration
    return when {
        active == null -> stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
        active.identity == IdentityState.REAUTH_REQUIRED || active.grant == GrantState.REVOKED ->
            stringResource(R.string.kiyori_account_connection_status_reauth) to AccountBadgeStyle.WARNING
        active.health == HealthState.LIMITED ->
            stringResource(R.string.kiyori_account_status_usage_limited) to AccountBadgeStyle.WARNING
        active.health == HealthState.OFFLINE ->
            stringResource(R.string.kiyori_account_status_offline_cached) to AccountBadgeStyle.WARNING
        active.grant == GrantState.GRANTED ->
            stringResource(R.string.kiyori_account_status_plan_granted) to AccountBadgeStyle.SUCCESS
        active.grant == GrantState.IDENTITY_ONLY ->
            stringResource(R.string.kiyori_account_status_identity_only) to AccountBadgeStyle.WARNING
        else ->
            stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
    }
}

@Composable
private fun resolveDeepSeekStatus(overview: ProviderConnectionOverview): Pair<String, AccountBadgeStyle> {
    val active = overview.activeRegistration
    return when {
        overview.busy -> stringResource(R.string.kiyori_account_connection_status_verifying) to AccountBadgeStyle.BRAND
        active != null && active.hasInferenceGrant ->
            stringResource(R.string.kiyori_account_connection_status_connected) to AccountBadgeStyle.SUCCESS
        active != null && active.identity == IdentityState.REAUTH_REQUIRED ->
            stringResource(R.string.kiyori_account_connection_status_reauth) to AccountBadgeStyle.WARNING
        overview.apiConfigCount > 0 ->
            stringResource(R.string.kiyori_account_status_api_only) to AccountBadgeStyle.BRAND
        !overview.hostAvailable ->
            stringResource(R.string.account_dsh_pair) to AccountBadgeStyle.NEUTRAL
        else ->
            stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
    }
}

internal val ProviderConnectionOverview.busy: Boolean
    get() = attempt == AttemptState.WAITING_BROWSER || attempt == AttemptState.EXCHANGING || attempt == AttemptState.VERIFYING

@Composable
private fun LoginNotice(message: Int) {
    Text(
        stringResource(message), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
