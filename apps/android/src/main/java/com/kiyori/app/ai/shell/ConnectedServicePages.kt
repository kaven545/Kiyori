package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.app.ai.navigation.LocalOpenUrlInBrowser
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
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatGptAccountDetailPage(
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val active = overview.activeRegistration
    val (statusText, statusStyle) = resolveChatGptStatus(overview)
    var catalogCount by remember(active?.connectionId, active?.grantEpoch) {
        mutableStateOf(
            active?.let { registration ->
                directory.cachedCatalog(registration.connectionId)?.takeIf {
                    registration.hasInferenceGrant &&
                        it.grantEpoch == registration.grantEpoch &&
                        !it.isExpired(System.currentTimeMillis())
                }?.models?.size
            },
        )
    }
    var catalogError by remember(active?.connectionId, active?.grantEpoch) { mutableStateOf(false) }
    var loadingCatalog by remember(active?.connectionId, active?.grantEpoch) { mutableStateOf(false) }
    var browserFailed by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf<ConnectionId?>(null) }
    var renew by remember(active?.connectionId, active?.grantEpoch) { mutableStateOf(false) }
    var confirmRemoveId by remember { mutableStateOf<ConnectionId?>(null) }

    val openInAppBrowser = LocalOpenUrlInBrowser.current
    val preferInAppBrowser = remember(context) {
        HostCodexProxyRelay.isEmbeddedProxyPreferredForBrowser(context)
    }
    var useSystemBrowser by rememberSaveable { mutableStateOf(!preferInAppBrowser) }
    val proxyRouteSummary = remember(context) {
        HostCodexProxyRelay.currentProxySummary(context)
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

    confirmSignOut?.let { target ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_account_logout),
            message = "退出后，使用这个旧套餐授权的对话将无法继续。Codex 客户端授权不受影响。",
            confirmText = stringResource(R.string.kiyori_account_logout),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            onConfirm = {
                confirmSignOut = null
                scope.launch(Dispatchers.IO) { directory.signOut(ConnectionProvider.CHATGPT, target) }
            },
            onDismiss = { confirmSignOut = null },
        )
    }
    if (renew && active != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.account_reconnect),
            message = stringResource(R.string.codex_retry_auth),
            onConfirm = {
                renew = false
                connect(active.connectionId)
            },
            onDismiss = { renew = false },
        )
    }
    confirmRemoveId?.let { targetId ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_account_detail_remove_device),
            message = stringResource(R.string.kiyori_account_detail_remove_confirm),
            confirmText = stringResource(R.string.kiyori_account_detail_remove_device),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            onConfirm = {
                confirmRemoveId = null
                scope.launch(Dispatchers.IO) { directory.removeFromDevice(ConnectionProvider.CHATGPT, targetId) }
            },
            onDismiss = { confirmRemoveId = null },
        )
    }

    val canAuthorize = overview.eligibilityMode == ChatGptEligibilityMode.LOCAL_PERSONAL_OR_OSS

    KiyoriCollapsingSettingsPage(
        title = "旧版 ChatGPT 套餐授权",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "chatgpt_hero") {
            ConnectedAccountDetailHero(
                painter = painterResource(R.drawable.ic_account_openai),
                iconTone = KiyoriSemanticTone.GREEN,
                title = active?.workspaceLabel ?: stringResource(R.string.kiyori_account_provider_chatgpt),
                subtitle = active?.let { reg -> reg.maskedIdentity ?: reg.displayLabel }
                    ?: "仅用于维护已绑定历史对话的旧套餐凭据，新建对话请使用 Codex 授权。",
                statusText = statusText,
                statusStyle = statusStyle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                if (overview.busy || loadingCatalog) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                catalogCount?.let { count ->
                    Text(
                        text = stringResource(R.string.kiyori_account_detail_model_count, count),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                active?.lastReportedUsageSummary?.let { usage ->
                    Text(
                        text = usage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                if (catalogError) LoginNotice(R.string.account_catalog_failed)
                if (browserFailed) LoginNotice(R.string.account_no_browser)
                if (overview.attempt == AttemptState.ERROR) {
                    LoginNotice(
                        when (overview.attemptMessageCode) {
                            "TIMEOUT" -> R.string.account_timeout
                            "BROWSER_MISSING" -> R.string.account_no_browser
                            else -> R.string.account_login_failed
                        },
                    )
                }
            }
        }

        val others = overview.registrations.filter { it.connectionId != active?.connectionId }
        if (others.isNotEmpty() && !overview.busy && !loadingCatalog) {
            item(key = "chatgpt_registrations") {
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.codex_other_accounts),
                    description = "",
                ) {
                    others.forEachIndexed { idx, reg ->
                        KiyoriSettingsRow(
                            title = reg.workspaceLabel ?: reg.displayLabel,
                            description = reg.maskedIdentity.orEmpty(),
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            icon = Icons.Outlined.VerifiedUser,
                            iconTone = KiyoriSemanticTone.BLUE,
                            value = stringResource(
                                when {
                                    reg.hasInferenceGrant -> R.string.kiyori_account_status_plan_granted
                                    reg.grant == GrantState.IDENTITY_ONLY -> R.string.kiyori_account_status_identity_only
                                    else -> R.string.kiyori_account_connection_status_reauth
                                },
                            ),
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
                    if (!canAuthorize) LoginNotice(R.string.kiyori_account_status_unsupported_build)
                    if (active == null && !overview.busy && canAuthorize) {
                        Text(
                            text = "本机暂无已选中的旧版套餐授权。新的对话请使用自有 API、本地模型或 Codex 官方授权。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                    if (overview.busy) {
                        if (overview.attempt == AttemptState.WAITING_BROWSER) {
                            if (active != null) {
                                Text(
                                    text = stringResource(
                                        if (overview.attemptMessageCode == "REAUTHORIZE") {
                                            R.string.codex_renew
                                        } else {
                                            R.string.codex_new_auth
                                        },
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            val deadline = directory.chatGptOwner.deadlineMillis
                            fun remaining() = ((deadline - System.currentTimeMillis() + 999) / 1000).coerceIn(0, 180)
                            var seconds by remember(deadline) { mutableStateOf(remaining()) }
                            LaunchedEffect(deadline) {
                                while (seconds > 0) {
                                    delay(1000)
                                    seconds = remaining()
                                }
                            }
                            Text(
                                text = stringResource(R.string.account_await, seconds),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.kiyori_account_connection_status_verifying),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                        if (active != null) {
                            Text(
                                text = stringResource(R.string.codex_cancel_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                        OutlinedButton(
                            onClick = directory.chatGptOwner::cancelActiveAttempt,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.codex_cancel_auth))
                        }
                    } else if (canAuthorize && active != null && !active.hasInferenceGrant) {
                        Button(
                            onClick = { connect(active.connectionId) },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.account_reconnect))
                        }
                    }
                    if (!overview.busy && active != null && active.hasInferenceGrant) {
                        Text(
                            text = stringResource(R.string.codex_access_ok),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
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
                            shape = KiyoriUiShapes.control,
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
                        color = colors.secondaryText,
                    )
                    if (openInAppBrowser != null && !overview.busy) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(false to "内置浏览器", true to "系统浏览器").forEach { (system, label) ->
                                FilterChip(
                                    selected = useSystemBrowser == system,
                                    onClick = {
                                        useSystemBrowser = system
                                        browserFailed = false
                                    },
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
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.kiyori_account_detail_usage_portal),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        if (!overview.busy && !loadingCatalog && active != null) {
            item(key = "chatgpt_manage") {
                KiyoriSettingsGroupSection(
                    title = "",
                    description = "",
                ) {
                    var hasRow = false
                    if (canAuthorize && active.hasInferenceGrant) {
                        KiyoriSettingsActionRow(
                            title = stringResource(R.string.account_reconnect),
                            description = "重新打开官方授权页续签当前工作区凭据",
                            icon = Icons.Outlined.Refresh,
                            iconTone = KiyoriSemanticTone.BLUE,
                            onClick = { renew = true },
                        )
                        hasRow = true
                    }
                    if (hasRow) KiyoriSettingsDivider()
                    KiyoriSettingsActionRow(
                        title = stringResource(R.string.kiyori_account_logout),
                        description = "撤销本机旧套餐令牌，历史聊天记录仍会保留",
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        onClick = { confirmSignOut = active.connectionId },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsActionRow(
                        title = stringResource(R.string.kiyori_account_detail_remove_device),
                        description = "彻底清除本机保存的该工作区记录与凭据",
                        icon = Icons.Outlined.DeleteOutline,
                        destructive = true,
                        onClick = { confirmRemoveId = active.connectionId },
                    )
                }
            }
        }

        item(key = "chatgpt_about") {
            KiyoriAccountFooterNote(stringResource(R.string.kiyori_account_detail_local_note))
        }
    }
}

@Composable
internal fun DeepSeekAccountDetailPage(
    onOpenModelConfig: () -> Unit,
    onOpenDshRuntime: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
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
            } catch (e: CancellationException) {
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

    if (confirmLogout) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_account_logout),
            message = stringResource(R.string.account_dsh_logout),
            confirmText = stringResource(R.string.kiyori_account_logout),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            onConfirm = {
                confirmLogout = false
                perform { host.signOut().getOrThrow() }
            },
            onDismiss = { confirmLogout = false },
        )
    }

    LaunchedEffect(directory) {
        apiConfigs = runCatching { directory.deepSeekApiProjection.listConfigs() }.getOrDefault(emptyList())
        directory.deepSeekBridge.updateApiConfigCount(apiConfigs.size)
    }

    val activeIdentity = overview.activeRegistration?.maskedIdentity
    val heroSubtitle = activeIdentity ?: stringResource(R.string.kiyori_account_provider_deepseek_desc)

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_service_deepseek_harness),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "deepseek_hero") {
            ConnectedAccountDetailHero(
                painter = painterResource(R.drawable.ic_account_deepseek),
                iconTone = KiyoriSemanticTone.BLUE,
                title = stringResource(R.string.kiyori_account_service_deepseek_harness),
                subtitle = heroSubtitle,
                statusText = statusText,
                statusStyle = statusStyle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                if (pending || overview.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (failed || overview.attempt == AttemptState.ERROR) {
                    LoginNotice(R.string.account_dsh_failed)
                }
            }
        }

        item(key = "deepseek_host_section") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_deepseek_host_section),
                description = "",
            ) {
                if (!overview.hostAvailable) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.account_dsh_pair_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        OutlinedTextField(
                            value = launchUrl,
                            onValueChange = { if (it.length <= 640) launchUrl = it },
                            enabled = !pending,
                            shape = KiyoriUiShapes.field,
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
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
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.account_dsh_pair))
                        }
                    }
                } else {
                    if (overview.busy) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "正在等待浏览器完成 DeepSeek 官方授权…",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                            OutlinedButton(
                                enabled = !pending,
                                onClick = { perform { host.cancelSignIn().getOrThrow() } },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    } else {
                        if (overview.activeRegistration?.hasInferenceGrant != true) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Button(
                                    enabled = !pending,
                                    onClick = {
                                        perform {
                                            val url = host.startLocalSignIn(
                                                BuildConfig.VERSION_NAME,
                                                Locale.getDefault().toLanguageTag(),
                                            ).getOrThrow()
                                            try {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                        .addCategory(Intent.CATEGORY_BROWSABLE),
                                                )
                                            } catch (e: Exception) {
                                                host.cancelSignIn()
                                                throw e
                                            }
                                        }
                                    },
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Text(stringResource(R.string.kiyori_account_provider_deepseek_sign_in))
                                }
                            }
                            KiyoriSettingsDivider()
                        }
                        KiyoriSettingsActionRow(
                            title = if (pending) "正在刷新…" else "刷新连接状态",
                            description = "向本机 DSH Host 同步当前登录资料与配对状态",
                            icon = Icons.Outlined.Refresh,
                            iconTone = KiyoriSemanticTone.BLUE,
                            loading = pending,
                            enabled = !pending,
                            onClick = { perform { host.syncSnapshot().getOrThrow() } },
                        )
                        KiyoriSettingsDivider()
                        KiyoriSettingsActionRow(
                            title = "DSH 运行时设置",
                            description = "探测会话协议、模型目录与运行时状态",
                            icon = Icons.Outlined.Tune,
                            iconTone = KiyoriSemanticTone.CYAN,
                            enabled = !pending,
                            onClick = onOpenDshRuntime,
                        )
                        if (overview.activeRegistration != null) {
                            KiyoriSettingsDivider()
                            KiyoriSettingsActionRow(
                                title = stringResource(R.string.kiyori_account_logout),
                                description = "退出本机 Host 登录态，会影响共用该 Host 的客户端",
                                icon = Icons.AutoMirrored.Outlined.Logout,
                                iconTone = KiyoriSemanticTone.ORANGE,
                                enabled = !pending,
                                onClick = { confirmLogout = true },
                            )
                        }
                        KiyoriSettingsDivider()
                        KiyoriSettingsActionRow(
                            title = stringResource(R.string.account_dsh_disconnect),
                            description = "断开本机配对连接，保留 Host 自身登录状态",
                            icon = Icons.Outlined.LinkOff,
                            destructive = true,
                            enabled = !pending,
                            onClick = { perform { host.disconnectHost() } },
                        )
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
                            color = colors.secondaryText,
                        )
                        FilledTonalButton(
                            onClick = onOpenModelConfig,
                            shape = KiyoriUiShapes.control,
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

        item(key = "deepseek_footer") {
            KiyoriAccountFooterNote(stringResource(R.string.kiyori_account_detail_local_note))
        }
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
        overview.hostAvailable ->
            stringResource(R.string.kiyori_account_status_pending_login) to AccountBadgeStyle.WARNING
        overview.apiConfigCount > 0 ->
            stringResource(R.string.kiyori_account_status_api_only) to AccountBadgeStyle.BRAND
        else ->
            stringResource(R.string.kiyori_account_status_unpaired) to AccountBadgeStyle.NEUTRAL
    }
}

internal val ProviderConnectionOverview.busy: Boolean
    get() = attempt == AttemptState.WAITING_BROWSER || attempt == AttemptState.EXCHANGING || attempt == AttemptState.VERIFYING

@Composable
private fun LoginNotice(message: Int) {
    Text(
        text = stringResource(message),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
