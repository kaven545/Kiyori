package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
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
import com.kiyori.platform.accounts.chatgpt.LoopbackCallbackReceiver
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
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val (statusText, statusStyle) = resolveChatGptStatus(overview)
    val active = overview.activeRegistration
    val subtitle = when {
        active != null && !active.workspaceLabel.isNullOrBlank() ->
            "${active.maskedIdentity ?: active.displayLabel} · ${active.workspaceLabel}"
        active != null -> active.maskedIdentity ?: active.displayLabel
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
                scope.launch { directory.signOut(ConnectionProvider.GOOGLE, active.connectionId) }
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
        item(key = "google_capabilities") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_capabilities_title),
                description = "",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AccountStatusPill(
                            text = if (active != null) {
                                stringResource(R.string.kiyori_account_connection_status_connected)
                            } else {
                                stringResource(R.string.kiyori_account_connection_status_disconnected)
                            },
                            style = if (active != null) AccountBadgeStyle.SUCCESS else AccountBadgeStyle.NEUTRAL,
                        )
                        AccountStatusPill(
                            text = if (overview.driveGranted) {
                                "Google Drive (appData)"
                            } else {
                                stringResource(R.string.kiyori_account_status_drive_not_granted)
                            },
                            style = if (overview.driveGranted) AccountBadgeStyle.BRAND else AccountBadgeStyle.NEUTRAL,
                        )
                    }
                    Text(
                        text = stringResource(R.string.kiyori_account_provider_google_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKiyoriSettingsColors.current.secondaryText,
                    )
                }
            }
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
                    Button(
                        onClick = { directory.googleOwner.beginSignInAttempt() },
                        enabled = overview.hostAvailable && directory.googleOwner.isConfigured,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.kiyori_account_provider_google_sign_in))
                    }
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
                            Icon(Icons.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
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
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val active = overview.activeRegistration
    val (statusText, statusStyle) = resolveChatGptStatus(overview)
    var catalogCount by remember(active?.connectionId, active?.grantEpoch) {
        mutableStateOf(active?.let { directory.cachedCatalog(it.connectionId)?.models?.size })
    }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var confirmRemoveId by remember { mutableStateOf<ConnectionId?>(null) }

    confirmRemoveId?.let { targetId ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_account_detail_remove_device),
            message = stringResource(R.string.kiyori_account_detail_remove_confirm),
            onConfirm = {
                confirmRemoveId = null
                scope.launch { directory.removeFromDevice(ConnectionProvider.CHATGPT, targetId) }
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
                title = active?.displayLabel ?: stringResource(R.string.kiyori_account_provider_chatgpt),
                subtitle = active?.let { reg ->
                    listOfNotNull(reg.maskedIdentity, reg.workspaceLabel).joinToString(" · ")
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
        if (overview.registrations.isNotEmpty()) {
            item(key = "chatgpt_registrations") {
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.kiyori_account_detail_registrations_title),
                    description = "",
                ) {
                    overview.registrations.forEachIndexed { idx, reg ->
                        KiyoriSettingsRow(
                            title = reg.workspaceLabel ?: reg.displayLabel,
                            description = reg.maskedIdentity ?: reg.connectionId.value.take(12),
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            icon = if (reg.isActive) Icons.Outlined.CheckCircle else Icons.Outlined.VerifiedUser,
                            iconTone = if (reg.isActive) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.BLUE,
                            value = if (reg.hasInferenceGrant) {
                                stringResource(R.string.kiyori_account_status_plan_granted)
                            } else {
                                stringResource(R.string.kiyori_account_status_identity_only)
                            },
                            onClick = {
                                scope.launch {
                                    directory.selectActiveRegistration(ConnectionProvider.CHATGPT, reg.connectionId)
                                }
                            },
                        )
                        if (idx != overview.registrations.lastIndex) KiyoriSettingsDivider()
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
                    val canAuthorize = overview.eligibilityMode != ChatGptEligibilityMode.DISABLED
                    Button(
                        onClick = {
                            scope.launch {
                                val receiver = LoopbackCallbackReceiver(expectedState = "")
                                receiver.close()
                                val request = directory.chatGptOwner.createLoginAttempt(
                                    redirectUri = "http://127.0.0.1:0/auth/callback",
                                    reloginConnectionId = active?.connectionId,
                                    requestPlanScope = true,
                                )
                                request.onSuccess { auth ->
                                    val liveReceiver = LoopbackCallbackReceiver(expectedState = auth.state)
                                    val liveAuth = directory.chatGptOwner.createLoginAttempt(
                                        redirectUri = liveReceiver.redirectUri,
                                        reloginConnectionId = active?.connectionId,
                                        requestPlanScope = true,
                                    ).getOrNull()
                                    if (liveAuth != null) {
                                        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(liveAuth.authorizeUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { context.startActivity(browserIntent) }
                                        val callback = liveReceiver.awaitCallback()
                                        callback.onSuccess { payload ->
                                            directory.chatGptOwner.completeCallback(payload, active?.connectionId)
                                        }.onFailure { err ->
                                            statusNotice = err.message
                                            directory.chatGptOwner.cancelActiveAttempt()
                                        }
                                    } else {
                                        liveReceiver.close()
                                    }
                                }.onFailure { err ->
                                    statusNotice = err.message
                                }
                            }
                        },
                        enabled = canAuthorize && overview.attempt != AttemptState.EXCHANGING,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (active != null && active.grant == GrantState.IDENTITY_ONLY) {
                                stringResource(R.string.kiyori_account_provider_chatgpt_authorize_plan)
                            } else {
                                stringResource(R.string.kiyori_account_provider_chatgpt_sign_in)
                            },
                        )
                    }
                    if (active != null && active.hasInferenceGrant) {
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    directory.chatGptOwner.refreshCatalog(active.connectionId)
                                        .onSuccess { catalog -> catalogCount = catalog.models.size }
                                        .onFailure { err -> statusNotice = err.message }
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
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/settings/usage")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.kiyori_account_detail_usage_portal),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    if (active != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        directory.signOut(ConnectionProvider.CHATGPT, active.connectionId)
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.kiyori_account_logout), modifier = Modifier.padding(start = 6.dp))
                            }
                            OutlinedButton(
                                onClick = { confirmRemoveId = active.connectionId },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.kiyori_account_detail_remove_device), modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                    statusNotice?.let { notice ->
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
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
    var feedback by remember { mutableStateOf<String?>(null) }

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
                        AccountStatusPill(
                            text = stringResource(R.string.kiyori_account_status_component_required),
                            style = AccountBadgeStyle.WARNING,
                        )
                        Text(
                            text = stringResource(R.string.kiyori_account_detail_deepseek_host_missing),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalKiyoriSettingsColors.current.secondaryText,
                        )
                    } else {
                        Button(
                            onClick = {
                                scope.launch {
                                    directory.deepSeekBridge.syncSnapshot().onFailure { feedback = it.message }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.kiyori_account_provider_deepseek_sign_in))
                        }
                    }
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
                feedback?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
        item(key = "deepseek_about") {
            KiyoriAccountLocalNoteCard()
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
        overview.driveGranted ->
            stringResource(R.string.kiyori_account_connection_status_connected) to AccountBadgeStyle.SUCCESS
        else ->
            stringResource(R.string.kiyori_account_status_drive_not_granted) to AccountBadgeStyle.SUCCESS
    }
}

@Composable
private fun resolveChatGptStatus(overview: ProviderConnectionOverview): Pair<String, AccountBadgeStyle> {
    if (overview.eligibilityMode == ChatGptEligibilityMode.DISABLED) {
        return stringResource(R.string.kiyori_account_status_unsupported_build) to AccountBadgeStyle.NEUTRAL
    }
    if (overview.attempt == AttemptState.WAITING_BROWSER) {
        return stringResource(R.string.kiyori_account_connection_status_waiting_browser) to AccountBadgeStyle.BRAND
    }
    if (overview.attempt == AttemptState.EXCHANGING || overview.attempt == AttemptState.VERIFYING) {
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
        active != null && active.hasInferenceGrant ->
            stringResource(R.string.kiyori_account_connection_status_connected) to AccountBadgeStyle.SUCCESS
        active != null && active.identity == IdentityState.REAUTH_REQUIRED ->
            stringResource(R.string.kiyori_account_connection_status_reauth) to AccountBadgeStyle.WARNING
        overview.apiConfigCount > 0 ->
            stringResource(R.string.kiyori_account_status_api_only) to AccountBadgeStyle.BRAND
        !overview.hostAvailable ->
            stringResource(R.string.kiyori_account_status_component_required) to AccountBadgeStyle.NEUTRAL
        else ->
            stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
    }
}
