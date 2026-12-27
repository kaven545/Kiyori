package com.kiyori.app.ai.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.kiyori.ui.components.accounts.AccountSite
import com.kiyori.ui.components.accounts.LocalAccountWeb
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.entitlement.KiyoriActivationCodeFormatter
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.accounts.kiyori.AccountActivityEvent
import com.kiyori.platform.accounts.kiyori.AccountCapabilities
import com.kiyori.platform.accounts.kiyori.AccountDevice
import com.kiyori.platform.accounts.kiyori.AccountLicense
import com.kiyori.platform.accounts.kiyori.AccountRequestException
import com.kiyori.platform.accounts.kiyori.AccountSession
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.platform.accounts.kiyori.RegistrationAvailability
import com.kiyori.platform.accounts.kiyori.SessionCleanup
import com.kiyori.platform.accounts.kiyori.SessionRevocation
import com.kiyori.ui.components.KiyoriActivationCodeField
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class AccountSheet {
    LOGIN, REGISTER, RECOVER, BIND_EMAIL, CHANGE_USERNAME, CHANGE_PASSWORD, REDEEM,
    DEVICES, SESSIONS, ACTIVITY, MIGRATE, DETAILS, NICKNAME
}

internal data class AccountForm(
    val first: String,
    val password: String,
    val email: String,
    val code: String,
    val newPassword: String?,
)

private data class BindingConfirmation(val license: AccountLicense, val bind: Boolean)

internal enum class KiyoriAccountSectionMode {
    FULL,
    DETAIL,
    ACCESS,
    SECURITY,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriAccountSection(
    mode: KiyoriAccountSectionMode = KiyoriAccountSectionMode.FULL,
    onOpenAccess: (() -> Unit)? = null,
    onOpenSecurity: (() -> Unit)? = null,
    onOpenKiyoriAccountDetail: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val owner = remember(context) { KiyoriAccountRepository.getInstance(context) }
    val accountWeb = LocalAccountWeb.current
    val portal = remember(owner) { AccountSite.portal(owner) }
    val view by owner.view.collectAsStateWithLifecycle()
    val moduleCatalogNames by owner.moduleCatalogNames.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val coroutineScope = rememberCoroutineScope()
    val colors = LocalKiyoriSettingsColors.current
    val scheme = MaterialTheme.colorScheme

    var sheet by remember { mutableStateOf<AccountSheet?>(null) }
    var capabilities by remember { mutableStateOf<AccountCapabilities?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var devices by remember { mutableStateOf<List<AccountDevice>?>(null) }
    var licenses by remember { mutableStateOf<List<AccountLicense>?>(null) }
    var sessions by remember { mutableStateOf<List<AccountSession>?>(null) }
    var activityEvents by remember { mutableStateOf<List<AccountActivityEvent>?>(null) }
    var source by remember { mutableStateOf("") }
    var loginPrefill by remember { mutableStateOf("") }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmRevokeOthers by remember { mutableStateOf(false) }
    var confirmBinding by remember { mutableStateOf<BindingConfirmation?>(null) }
    var renamingDevice by remember { mutableStateOf<AccountDevice?>(null) }
    var revokingDevice by remember { mutableStateOf<AccountDevice?>(null) }

    fun perform(success: String? = null, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        result = null
        coroutineScope.launch {
            try {
                action()
                result = success
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                result = (error as? AccountRequestException)?.code ?: "network_error"
            } finally {
                busy = false
            }
        }
    }

    fun refreshAccountCapabilities(target: AccountSheet) {
        perform {
            capabilities = owner.capabilities()
            if (target == AccountSheet.CHANGE_USERNAME && capabilities?.accountManagement == true) {
                owner.refreshProfile()
            }
        }
    }

    fun openAccountForm(target: AccountSheet) {
        sheet = target
        result = null
        if (target in setOf(AccountSheet.REGISTER, AccountSheet.RECOVER, AccountSheet.CHANGE_USERNAME, AccountSheet.CHANGE_PASSWORD, AccountSheet.BIND_EMAIL)) {
            refreshAccountCapabilities(target)
        }
    }

    LaunchedEffect(owner, mode) {
        owner.initialize()
        if (mode == KiyoriAccountSectionMode.ACCESS || mode == KiyoriAccountSectionMode.SECURITY) {
            if (owner.view.value.configured) {
                try {
                    capabilities = owner.capabilities()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    capabilities = null
                }
            }
            return@LaunchedEffect
        }
        if (owner.view.value.configured) {
            try {
                capabilities = owner.capabilities()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                capabilities = null
            }
            if (capabilities?.moduleCatalog == true) {
                try {
                    owner.fetchModuleCatalog()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Built-in catalog descriptors remain available offline.
                }
            }
            if (owner.view.value.uid != null) {
                try {
                    if (capabilities?.accountManagement == true || capabilities?.emailBinding == true) owner.refreshProfile()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // The encrypted profile is available until it can be refreshed.
                }
                try {
                    owner.refreshEntitlement()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // The repository retains verified local access on transport failures.
                }
            }
        }
    }
    LaunchedEffect(owner, lifecycle, view.offlineUntil, mode) {
        if (mode != KiyoriAccountSectionMode.FULL && mode != KiyoriAccountSectionMode.DETAIL) {
            return@LaunchedEffect
        }
        if (view.offlineUntil == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                owner.refreshLocalState()
                delay(15_000)
            }
        }
    }

    fun loadDevices() = perform { devices = owner.devices() }
    fun loadSessions() = perform { sessions = owner.sessions() }
    fun loadActivity() = perform { activityEvents = owner.activity() }

    val signedIn = view.uid != null
    val cleanupUnconfirmed = view.exit?.local == SessionCleanup.UNCONFIRMED
    val revocationUnconfirmed = view.exit?.remote == SessionRevocation.UNCONFIRMED
    val exitPending = view.exit?.pending == true
    val isPositiveResult = result in setOf(
        "entitlement_refreshed", "binding_saved", "uid_copied", "email_bound", "email_changed",
        "username_changed", "password_changed", "account_created", "migration_sent",
        "device_renamed", "device_revoked_done", "session_revoked", "sessions_others_revoked",
    )

    Column(Modifier.fillMaxWidth()) {
        if (cleanupUnconfirmed || revocationUnconfirmed || exitPending) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.control,
                color = if (exitPending) scheme.surfaceVariant else scheme.errorContainer,
                contentColor = if (exitPending) scheme.onSurfaceVariant else scheme.onErrorContainer,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (exitPending) Text(stringResource(R.string.kiyori_account_status_logout_pending))
                    if (cleanupUnconfirmed) Text(stringResource(R.string.kiyori_account_cleanup_unconfirmed))
                    if (revocationUnconfirmed) Text(stringResource(R.string.kiyori_account_logout_unconfirmed))
                    if (cleanupUnconfirmed && !exitPending) {
                        TextButton(enabled = !busy, onClick = { perform { owner.retryLocalCleanup() } }) {
                            Text(stringResource(R.string.kiyori_account_retry_cleanup))
                        }
                    }
                }
            }
        }
        // Primary Identity Hero Card
        if (mode == KiyoriAccountSectionMode.FULL || mode == KiyoriAccountSectionMode.DETAIL) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
                contentColor = colors.primaryText,
            ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (signedIn) {
                    val displayName = view.nickname?.takeIf { it.isNotBlank() }
                        ?: view.username
                        ?: stringResource(R.string.kiyori_account_title)
                    val initial = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(scheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onPrimary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                AccountStatusPill(
                                    text = stringResource(accountStatus(view.state)),
                                    style = accountStateBadgeStyle(view.state),
                                )
                            }
                            view.username?.let { user ->
                                Text(
                                    text = "@$user",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }

                    // Copyable UID + Plan summary row
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val uidText = view.uid.orEmpty()
                        Surface(
                            modifier = Modifier
                                .clip(KiyoriUiShapes.small)
                                .clickable {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Kiyori UID", uidText))
                                    result = "uid_copied"
                                },
                            shape = KiyoriUiShapes.small,
                            color = colors.pageBackground,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.kiyori_account_uid, uidText),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.secondaryText,
                                )
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = stringResource(R.string.kiyori_account_copy_uid),
                                    tint = colors.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        view.plan?.let { plan ->
                            AccountStatusPill(text = plan, style = AccountBadgeStyle.BRAND)
                        }
                        AccountStatusPill(
                            text = stringResource(R.string.kiyori_account_security_hw_protected),
                            style = AccountBadgeStyle.SUCCESS,
                        )
                        if (view.email != null) {
                            AccountStatusPill(
                                text = stringResource(R.string.kiyori_account_security_email_verified),
                                style = AccountBadgeStyle.SUCCESS,
                            )
                        }
                    }

                    // Expiry / Offline metadata strip
                    val metaParts = buildList {
                        view.expiresAt?.let {
                            add(stringResource(R.string.kiyori_account_license_until, formatAccountTime(Instant.parse(it))))
                        }
                        view.offlineUntil?.let {
                            add(stringResource(R.string.kiyori_account_offline_until, formatAccountTime(Instant.ofEpochSecond(it))))
                        }
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }

                    // Unbound email security nudge
                    if (view.email == null && capabilities?.emailBinding == true) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = scheme.tertiaryContainer.copy(alpha = 0.65f),
                            contentColor = scheme.onTertiaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(
                                    text = stringResource(R.string.kiyori_account_email_unbound_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(enabled = !busy, onClick = { openAccountForm(AccountSheet.BIND_EMAIL) }) {
                                    Text(stringResource(R.string.kiyori_account_bind_email))
                                }
                            }
                        }
                    }
                } else {
                    // Signed-out flagship brand card
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.Shield,
                            tone = KiyoriSemanticTone.GREEN,
                            contentDescription = null,
                            containerSize = 48.dp,
                            iconSize = 26.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.kiyori_account_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(
                                    if (view.configured) R.string.kiyori_account_summary else R.string.kiyori_account_unconfigured,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                    }

                    if (view.configured && !cleanupUnconfirmed && !exitPending) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AccountStatusPill(stringResource(R.string.kiyori_account_feature_hardware), AccountBadgeStyle.BRAND)
                            AccountStatusPill(stringResource(R.string.kiyori_account_feature_offline), AccountBadgeStyle.NEUTRAL)
                            AccountStatusPill(stringResource(R.string.kiyori_account_feature_selfservice), AccountBadgeStyle.NEUTRAL)
                        }
                        Button(
                            enabled = !busy,
                            onClick = { loginPrefill = ""; result = null; sheet = AccountSheet.LOGIN },
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(vertical = 13.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.kiyori_account_login), style = MaterialTheme.typography.titleSmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilledTonalButton(
                                enabled = !busy,
                                onClick = { openAccountForm(AccountSheet.REGISTER) },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.kiyori_account_register))
                            }
                            OutlinedButton(
                                enabled = !busy,
                                onClick = { openAccountForm(AccountSheet.RECOVER) },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.kiyori_account_recover))
                            }
                        }
                    }
                }

                if (sheet == null) {
                    val reducedMotion = rememberKiyoriReducedMotion()
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    AnimatedVisibility(
                        visible = result != null,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        result?.let { code ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                                color = if (isPositiveResult) scheme.primaryContainer else scheme.errorContainer,
                                contentColor = if (isPositiveResult) scheme.onPrimaryContainer else scheme.onErrorContainer,
                            ) {
                                Text(
                                    text = stringResource(accountStatus(code)),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp, vertical = 9.dp)
                                        .semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        if (mode == KiyoriAccountSectionMode.DETAIL && signedIn) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriAccountNavigationCard(
                    title = stringResource(R.string.kiyori_account_access_group),
                    description = stringResource(R.string.kiyori_account_access_summary),
                    icon = Icons.Outlined.Devices,
                    iconTone = KiyoriSemanticTone.BLUE,
                    onClick = { onOpenAccess?.invoke() },
                )
                KiyoriAccountNavigationCard(
                    title = stringResource(R.string.kiyori_account_security_group),
                    description = stringResource(R.string.kiyori_account_security_summary),
                    icon = Icons.Outlined.Security,
                    iconTone = KiyoriSemanticTone.CYAN,
                    onClick = { onOpenSecurity?.invoke() },
                )
            }
        }

        if ((mode == KiyoriAccountSectionMode.ACCESS || mode == KiyoriAccountSectionMode.SECURITY) && sheet == null) {
            if (result != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.control,
                    color = if (isPositiveResult) scheme.primaryContainer else scheme.errorContainer,
                    contentColor = if (isPositiveResult) scheme.onPrimaryContainer else scheme.onErrorContainer,
                ) {
                    Text(
                        text = stringResource(accountStatus(result.orEmpty())),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }

        if (signedIn && (mode == KiyoriAccountSectionMode.FULL || mode == KiyoriAccountSectionMode.ACCESS)) {
            KiyoriSettingsGroupSection(stringResource(R.string.kiyori_account_access_group), "") {
                AccountRow(
                    title = R.string.kiyori_account_redeem,
                    enabled = !busy,
                    description = stringResource(R.string.kiyori_account_redeem_summary),
                    icon = Icons.Outlined.ConfirmationNumber,
                    iconTone = KiyoriSemanticTone.ORANGE,
                ) { result = null; sheet = AccountSheet.REDEEM }
                KiyoriSettingsDivider()
                AccountRow(
                    title = R.string.kiyori_account_details,
                    enabled = !busy,
                    description = stringResource(R.string.kiyori_account_details_summary),
                    value = view.plan ?: stringResource(accountStatus(view.state)),
                    icon = Icons.Outlined.VerifiedUser,
                    iconTone = KiyoriSemanticTone.GREEN,
                ) {
                    result = null
                    licenses = null
                    sheet = AccountSheet.DETAILS
                    if (capabilities?.selfServiceBindings == true) perform { licenses = owner.licenses() }
                }
                KiyoriSettingsDivider()
                AccountRow(
                    title = R.string.kiyori_account_devices,
                    enabled = !busy,
                    description = stringResource(R.string.kiyori_account_devices_summary),
                    icon = Icons.Outlined.Devices,
                    iconTone = KiyoriSemanticTone.BLUE,
                ) {
                    devices = null
                    sheet = AccountSheet.DEVICES
                    loadDevices()
                }
                if (capabilities?.sessionManagement == true) {
                    KiyoriSettingsDivider()
                    AccountRow(
                        title = R.string.kiyori_account_sessions,
                        enabled = !busy,
                        description = stringResource(R.string.kiyori_account_sessions_summary),
                        icon = Icons.Outlined.Security,
                        iconTone = KiyoriSemanticTone.CYAN,
                    ) {
                        sessions = null
                        sheet = AccountSheet.SESSIONS
                        loadSessions()
                    }
                }
                KiyoriSettingsDivider()
                AccountRow(
                    title = R.string.kiyori_account_refresh,
                    enabled = !busy,
                    description = stringResource(R.string.kiyori_account_refresh_summary),
                    icon = Icons.Outlined.Sync,
                    iconTone = KiyoriSemanticTone.GREEN,
                ) {
                    perform("entitlement_refreshed") { owner.refreshEntitlement() }
                }
            }
        }

        if (signedIn && (mode == KiyoriAccountSectionMode.FULL || mode == KiyoriAccountSectionMode.SECURITY)) {
            KiyoriSettingsGroupSection(stringResource(R.string.kiyori_account_security_group), "") {
                AccountRow(
                    title = R.string.kiyori_account_nickname,
                    enabled = !busy,
                    value = view.nickname.orEmpty(),
                    icon = Icons.Outlined.Badge,
                    iconTone = KiyoriSemanticTone.BLUE,
                ) { result = null; sheet = AccountSheet.NICKNAME }
                KiyoriSettingsDivider()
                AccountRow(
                    title = R.string.kiyori_account_change_username,
                    enabled = !busy,
                    value = view.username?.let { "@$it" }.orEmpty(),
                    icon = Icons.Outlined.AlternateEmail,
                    iconTone = KiyoriSemanticTone.PURPLE,
                ) { openAccountForm(AccountSheet.CHANGE_USERNAME) }
                KiyoriSettingsDivider()
                val email = view.email
                val canEditEmail = (email == null && capabilities?.emailBinding == true) ||
                    (email != null && capabilities?.emailChange == true)
                AccountRow(
                    title = if (email != null) R.string.kiyori_account_change_email else R.string.kiyori_account_bind_email,
                    enabled = !busy && canEditEmail,
                    description = if (email != null) {
                        stringResource(R.string.kiyori_account_verified_email, email)
                    } else {
                        stringResource(R.string.kiyori_account_email_unbound_hint)
                    },
                    value = if (email != null) null else stringResource(R.string.kiyori_account_email_unbound_value),
                    icon = Icons.Outlined.Email,
                    iconTone = if (email != null) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                ) { openAccountForm(AccountSheet.BIND_EMAIL) }
                KiyoriSettingsDivider()
                AccountRow(
                    title = R.string.kiyori_account_change_password,
                    enabled = !busy,
                    icon = Icons.Outlined.Key,
                    iconTone = KiyoriSemanticTone.PURPLE,
                ) { openAccountForm(AccountSheet.CHANGE_PASSWORD) }
                if (capabilities?.activityLog == true) {
                    KiyoriSettingsDivider()
                    AccountRow(
                        title = R.string.kiyori_account_activity,
                        enabled = !busy,
                        description = stringResource(R.string.kiyori_account_activity_summary),
                        icon = Icons.Outlined.History,
                        iconTone = KiyoriSemanticTone.CYAN,
                    ) {
                        activityEvents = null
                        sheet = AccountSheet.ACTIVITY
                        loadActivity()
                    }
                }
                if (portal != null && accountWeb != null) {
                    KiyoriSettingsDivider()
                    AccountRow(
                        title = R.string.kiyori_account_open_web_portal,
                        enabled = !busy,
                        description = stringResource(R.string.kiyori_account_open_web_portal_summary),
                        icon = Icons.Outlined.OpenInBrowser,
                        iconTone = KiyoriSemanticTone.BLUE,
                    ) {
                        accountWeb.open(portal)
                    }
                }
                KiyoriSettingsDivider()
                AccountRow(
                    title = R.string.kiyori_account_logout,
                    enabled = !busy,
                    icon = Icons.AutoMirrored.Outlined.Logout,
                    iconTone = KiyoriSemanticTone.RED,
                ) { confirmLogout = true }
            }
        }

        if ((mode == KiyoriAccountSectionMode.ACCESS || mode == KiyoriAccountSectionMode.SECURITY) &&
            !signedIn && !cleanupUnconfirmed && !exitPending
        ) {
            KiyoriSettingsGroupSection(
                title = stringResource(
                    if (mode == KiyoriAccountSectionMode.ACCESS) {
                        R.string.kiyori_account_access_group
                    } else {
                        R.string.kiyori_account_security_group
                    },
                ),
                description = "",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.kiyori_account_signed_out_required),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText,
                    )
                    if (onOpenKiyoriAccountDetail != null) {
                        Button(
                            onClick = { onOpenKiyoriAccountDetail?.invoke() },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.kiyori_account_open_detail))
                        }
                    }
                }
            }
        }
    }

    // Confirmation Dialogs
    if (confirmLogout) KiyoriConfirmDialog(
        title = stringResource(R.string.kiyori_account_logout),
        message = stringResource(R.string.kiyori_account_logout_message),
        destructive = true,
        busy = busy,
        onConfirm = { confirmLogout = false; perform { owner.logout() } },
        onDismiss = { confirmLogout = false },
    )
    if (confirmRevokeOthers) KiyoriConfirmDialog(
        title = stringResource(R.string.kiyori_account_session_revoke_others),
        message = stringResource(R.string.kiyori_account_session_revoke_others_message),
        destructive = true,
        busy = busy,
        onConfirm = {
            confirmRevokeOthers = false
            perform("sessions_others_revoked") {
                owner.revokeOtherSessions()
                sessions = owner.sessions()
            }
        },
        onDismiss = { confirmRevokeOthers = false },
    )
    confirmBinding?.let { change ->
        KiyoriConfirmDialog(
            title = stringResource(if (change.bind) R.string.kiyori_account_bind_device else R.string.kiyori_account_unbind_device),
            message = stringResource(
                if (change.bind) R.string.kiyori_account_bind_device_message else R.string.kiyori_account_unbind_device_message,
                change.license.plan,
            ),
            destructive = !change.bind,
            busy = busy,
            onDismiss = { confirmBinding = null },
            onConfirm = {
                confirmBinding = null
                perform("binding_saved") {
                    owner.changeBinding(change.license, change.bind)
                    licenses = owner.licenses()
                    if (change.bind) {
                        try {
                            owner.refreshEntitlement()
                        } catch (error: AccountRequestException) {
                            if (error.code != "ticket_transfer_pending") throw error
                        }
                    }
                }
            },
        )
    }

    // Rename Device Dialog
    renamingDevice?.let { target ->
        var label by remember(target.id) { mutableStateOf(target.label) }
        KiyoriAlertDialog(
            onDismissRequest = { if (!busy) renamingDevice = null },
            title = { Text(stringResource(R.string.kiyori_account_device_rename_title)) },
            text = {
                KiyoriOutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(64) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.kiyori_account_device_label)) },
                    enabled = !busy,
                    singleLine = true,
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )
            },
            dismissButton = { KiyoriDialogDismissButton(stringResource(R.string.cancel), { renamingDevice = null }, enabled = !busy) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(R.string.confirm),
                    enabled = label.isNotBlank() && label.trim() != target.label,
                    busy = busy,
                    onClick = {
                        val nextLabel = label.trim()
                        renamingDevice = null
                        perform("device_renamed") {
                            owner.renameDevice(target.id, nextLabel)
                            devices = owner.devices()
                        }
                    },
                )
            },
            properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
        )
    }

    // Self-Revoke Device Dialog (password-verified)
    revokingDevice?.let { target ->
        var currentPassword by remember(target.id) { mutableStateOf("") }
        KiyoriAlertDialog(
            onDismissRequest = { if (!busy) revokingDevice = null },
            title = { Text(stringResource(R.string.kiyori_account_device_revoke_self)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.kiyori_account_device_revoke_message, target.label),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    AccountPasswordFieldV2(
                        value = currentPassword,
                        onChange = { currentPassword = it },
                        label = R.string.kiyori_account_current_password,
                        enabled = !busy,
                    )
                }
            },
            dismissButton = { KiyoriDialogDismissButton(stringResource(R.string.cancel), { revokingDevice = null }, enabled = !busy) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = stringResource(R.string.kiyori_account_device_revoke_self),
                    enabled = currentPassword.isNotEmpty(),
                    busy = busy,
                    destructive = true,
                    onClick = {
                        val pw = currentPassword
                        revokingDevice = null
                        perform("device_revoked_done") {
                            owner.revokeOwnDevice(target.id, pw)
                            devices = owner.devices()
                        }
                    },
                )
            },
            properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
        )
    }

    val visible = sheet
    if (visible != null && confirmBinding == null && renamingDevice == null && revokingDevice == null && !confirmRevokeOthers) {
        val dismiss = { if (!busy) { sheet = null; result = null } }
        when (visible) {
            AccountSheet.LOGIN, AccountSheet.REGISTER, AccountSheet.RECOVER -> {
                KiyoriAccountAuthFlowDialog(
                    mode = visible,
                    initialLogin = loginPrefill,
                    capabilities = capabilities,
                    busy = busy,
                    status = result,
                    onSwitchMode = { target -> openAccountForm(target) },
                    onRetryCapabilities = { refreshAccountCapabilities(visible) },
                    onSendCode = { email, sent ->
                        perform("email_code_sent") {
                            when (visible) {
                                AccountSheet.REGISTER -> owner.sendRegistrationCode(email)
                                else -> owner.sendRecoveryCode(email)
                            }
                            sent()
                        }
                    },
                    onSubmit = { submittedMode, form ->
                        val success = when (submittedMode) {
                            AccountSheet.REGISTER -> "account_created"
                            AccountSheet.RECOVER -> if (form.newPassword == null) "username_recovered" else "password_recovered"
                            else -> null
                        }
                        perform(success) {
                            when (submittedMode) {
                                AccountSheet.LOGIN -> owner.login(form.first, form.password)
                                AccountSheet.REGISTER -> {
                                    owner.register(form.first, form.email, form.code, form.password)
                                    loginPrefill = form.first
                                }
                                AccountSheet.RECOVER -> {
                                    loginPrefill = owner.recoverAccount(form.email, form.code, form.newPassword)
                                }
                                else -> Unit
                            }
                            sheet = when (submittedMode) {
                                AccountSheet.REGISTER, AccountSheet.RECOVER -> AccountSheet.LOGIN
                                else -> null
                            }
                        }
                    },
                    onDismiss = dismiss,
                )
            }

            AccountSheet.DETAILS -> {
                AccountEntitlementsDrawer(
                    view = view,
                    capabilities = capabilities,
                    licenses = licenses,
                    moduleNames = moduleCatalogNames,
                    busy = busy,
                    status = result,
                    onRefresh = {
                        perform {
                            if (capabilities?.moduleCatalog == true) {
                                runCatching { owner.fetchModuleCatalog() }
                            }
                            licenses = owner.licenses()
                        }
                    },
                    onBind = { confirmBinding = BindingConfirmation(it, true) },
                    onUnbind = { confirmBinding = BindingConfirmation(it, false) },
                    onDismiss = dismiss,
                )
            }

            AccountSheet.REDEEM -> {
                var codeDraft by remember { mutableStateOf("") }
                var pasteFeedback by remember { mutableStateOf<String?>(null) }
                val pasteDetectedText = stringResource(R.string.kiyori_account_redeem_paste_detected)
                val pasteUnrecognizedText = stringResource(R.string.kiyori_account_redeem_paste_unrecognized)
                KiyoriAlertDialog(
                    onDismissRequest = dismiss,
                    title = { Text(stringResource(R.string.kiyori_account_redeem)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.kiyori_account_redeem_summary),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                            KiyoriActivationCodeField(
                                value = codeDraft,
                                onValueChange = {
                                    codeDraft = it
                                    pasteFeedback = null
                                },
                                label = stringResource(R.string.kiyori_account_code),
                                placeholder = "KIYORI-XXXXX-XXXXX-XXXXX-XXXXX-XXXXXX",
                                pasteContentDescription = stringResource(R.string.kiyori_account_redeem_smart_paste),
                                enabled = !busy,
                                supportingText = pasteFeedback ?: stringResource(R.string.kiyori_account_redeem_paste_hint),
                                onDone = {
                                    if (!busy && KiyoriActivationCodeFormatter.isValidFormat(codeDraft)) {
                                        perform("entitlement_refreshed") {
                                            owner.redeem(codeDraft)
                                            sheet = null
                                        }
                                    }
                                },
                                onPasteResult = { found ->
                                    pasteFeedback = if (found) pasteDetectedText else pasteUnrecognizedText
                                },
                            )
                            result?.let { code ->
                                Text(
                                    text = stringResource(accountStatus(code)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.error,
                                )
                            }
                        }
                    },
                    dismissButton = { KiyoriDialogDismissButton(stringResource(R.string.cancel), dismiss, enabled = !busy) },
                    confirmButton = {
                        KiyoriDialogConfirmButton(
                            text = stringResource(R.string.kiyori_account_redeem),
                            enabled = !busy && codeDraft.isNotBlank(),
                            busy = busy,
                            onClick = {
                                perform("entitlement_refreshed") {
                                    owner.redeem(codeDraft)
                                    sheet = null
                                }
                            },
                        )
                    },
                    properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
                )
            }

            AccountSheet.DEVICES -> {
                AccountDevicesDrawer(
                    view = view,
                    capabilities = capabilities,
                    devices = devices,
                    busy = busy,
                    status = result,
                    onRefresh = ::loadDevices,
                    onRename = { renamingDevice = it },
                    onRevoke = { revokingDevice = it },
                    onMigrate = { source = it.id; sheet = AccountSheet.MIGRATE; result = null },
                    onDismiss = dismiss,
                )
            }

            AccountSheet.SESSIONS -> {
                AccountSessionsDrawer(
                    sessions = sessions,
                    busy = busy,
                    status = result,
                    onRefresh = ::loadSessions,
                    onRevokeSession = { target ->
                        perform("session_revoked") {
                            owner.revokeSession(target.id)
                            sessions = owner.sessions()
                        }
                    },
                    onRevokeOthers = { confirmRevokeOthers = true },
                    onDismiss = dismiss,
                )
            }

            AccountSheet.ACTIVITY -> {
                AccountActivityDrawer(
                    events = activityEvents,
                    busy = busy,
                    status = result,
                    onRefresh = ::loadActivity,
                    onDismiss = dismiss,
                )
            }

            else -> {
                val unavailable = unavailableAccountFeature(visible, capabilities)
                if (unavailable != null) {
                    KiyoriAlertDialog(
                        onDismissRequest = dismiss,
                        title = { Text(stringResource(accountSheetTitle(visible))) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (busy) CircularProgressIndicator()
                                else Text(stringResource(unavailable))
                                result?.let { Text(stringResource(accountStatus(it))) }
                            }
                        },
                        dismissButton = { KiyoriDialogDismissButton(stringResource(R.string.cancel), dismiss, enabled = !busy) },
                        confirmButton = {
                            KiyoriDialogConfirmButton(
                                stringResource(R.string.kiyori_account_retry_status),
                                onClick = { refreshAccountCapabilities(visible) },
                                busy = busy,
                            )
                        },
                    )
                    return
                }
                AccountInputDialog(
                    sheet = visible,
                    initialValue = when (visible) {
                        AccountSheet.LOGIN -> loginPrefill
                        AccountSheet.CHANGE_USERNAME -> view.username.orEmpty()
                        else -> view.nickname.orEmpty()
                    },
                    busy = busy,
                    status = result,
                    onDismiss = dismiss,
                    onSendCode = { email, sent ->
                        perform("email_code_sent") {
                            when (visible) {
                                AccountSheet.REGISTER -> owner.sendRegistrationCode(email)
                                AccountSheet.RECOVER -> owner.sendRecoveryCode(email)
                                else -> owner.sendBindingCode(email)
                            }
                            sent()
                        }
                    },
                ) { form ->
                    val changingEmail = visible == AccountSheet.BIND_EMAIL && view.email != null
                    val success = when (visible) {
                        AccountSheet.MIGRATE -> "migration_sent"
                        AccountSheet.REGISTER -> "account_created"
                        AccountSheet.BIND_EMAIL -> if (changingEmail) "email_changed" else "email_bound"
                        AccountSheet.CHANGE_USERNAME -> "username_changed"
                        AccountSheet.CHANGE_PASSWORD -> "password_changed"
                        AccountSheet.RECOVER -> if (form.newPassword == null) "username_recovered" else "password_recovered"
                        else -> null
                    }
                    perform(success) {
                        when (visible) {
                            AccountSheet.LOGIN -> owner.login(form.first, form.password)
                            AccountSheet.REGISTER -> {
                                owner.register(form.first, form.email, form.code, form.password)
                                loginPrefill = form.first
                            }
                            AccountSheet.RECOVER -> {
                                loginPrefill = owner.recoverAccount(form.email, form.code, form.newPassword)
                            }
                            AccountSheet.BIND_EMAIL -> owner.bindEmail(form.email, form.code, form.password)
                            AccountSheet.CHANGE_USERNAME -> owner.changeUsername(form.first, form.password)
                            AccountSheet.CHANGE_PASSWORD -> {
                                val username = view.username ?: view.email.orEmpty()
                                owner.changePassword(form.password, requireNotNull(form.newPassword))
                                loginPrefill = username
                            }
                            AccountSheet.REDEEM -> owner.redeem(form.first)
                            AccountSheet.MIGRATE -> owner.requestMigration(source, form.first)
                            AccountSheet.NICKNAME -> owner.updateNickname(form.first)
                            AccountSheet.DEVICES, AccountSheet.SESSIONS, AccountSheet.ACTIVITY, AccountSheet.DETAILS -> Unit
                        }
                        sheet = when (visible) {
                            AccountSheet.REGISTER, AccountSheet.RECOVER -> AccountSheet.LOGIN
                            AccountSheet.CHANGE_PASSWORD ->
                                AccountSheet.LOGIN.takeIf { owner.view.value.exit?.local == SessionCleanup.CLEARED }
                            else -> null
                        }
                    }
                }
            }
        }
    }
}

internal fun unavailableAccountFeature(sheet: AccountSheet, capabilities: AccountCapabilities?): Int? = when (sheet) {
    AccountSheet.REGISTER -> when (capabilities?.registration) {
        RegistrationAvailability.OPEN -> null
        RegistrationAvailability.CLOSED -> R.string.kiyori_account_registration_closed
        RegistrationAvailability.EMAIL_UNAVAILABLE -> R.string.kiyori_account_email_unavailable
        RegistrationAvailability.SERVER_UPGRADE_REQUIRED -> R.string.kiyori_account_registration_upgrade
        null -> R.string.kiyori_account_status_unavailable
    }
    AccountSheet.RECOVER -> when {
        capabilities == null -> R.string.kiyori_account_status_unavailable
        capabilities.emailRecovery -> null
        !capabilities.accountManagement -> R.string.kiyori_account_management_upgrade
        else -> R.string.kiyori_account_email_unavailable
    }
    AccountSheet.CHANGE_USERNAME, AccountSheet.CHANGE_PASSWORD -> when {
        capabilities == null -> R.string.kiyori_account_status_unavailable
        capabilities.accountManagement -> null
        else -> R.string.kiyori_account_management_upgrade
    }
    else -> null
}

internal fun accountSheetTitle(sheet: AccountSheet): Int = when (sheet) {
    AccountSheet.LOGIN -> R.string.kiyori_account_login
    AccountSheet.REGISTER -> R.string.kiyori_account_register
    AccountSheet.RECOVER -> R.string.kiyori_account_recover
    AccountSheet.BIND_EMAIL -> R.string.kiyori_account_bind_email
    AccountSheet.CHANGE_USERNAME -> R.string.kiyori_account_change_username
    AccountSheet.CHANGE_PASSWORD -> R.string.kiyori_account_change_password
    AccountSheet.REDEEM -> R.string.kiyori_account_redeem
    AccountSheet.DEVICES -> R.string.kiyori_account_devices
    AccountSheet.SESSIONS -> R.string.kiyori_account_sessions
    AccountSheet.ACTIVITY -> R.string.kiyori_account_activity
    AccountSheet.MIGRATE -> R.string.kiyori_account_migrate
    AccountSheet.DETAILS -> R.string.kiyori_account_details
    AccountSheet.NICKNAME -> R.string.kiyori_account_nickname
}

@Composable
private fun AccountRow(
    title: Int,
    enabled: Boolean,
    description: String = "",
    value: String? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    onClick: () -> Unit,
) {
    KiyoriSettingsRow(
        title = stringResource(title),
        description = description,
        kind = KiyoriSettingsRowKind.NAVIGATION,
        icon = icon,
        iconTone = iconTone,
        value = value?.takeIf(String::isNotBlank),
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal fun AccountInputDialog(
    sheet: AccountSheet,
    initialValue: String,
    busy: Boolean,
    status: String?,
    onDismiss: () -> Unit,
    onSendCode: (String, () -> Unit) -> Unit,
    onSubmit: (AccountForm) -> Unit,
) {
    val context = LocalContext.current
    var first by remember(sheet, initialValue) {
        mutableStateOf(if (sheet in setOf(AccountSheet.NICKNAME, AccountSheet.LOGIN, AccountSheet.CHANGE_USERNAME)) initialValue else "")
    }
    var password by remember(sheet) { mutableStateOf("") }
    var email by remember(sheet) { mutableStateOf("") }
    var code by remember(sheet) { mutableStateOf("") }
    var cooldownUntil by remember(sheet) { mutableLongStateOf(0L) }
    var remainingSeconds by remember(sheet) { mutableIntStateOf(0) }
    var resetPassword by remember(sheet) { mutableStateOf(false) }
    var newPassword by remember(sheet) { mutableStateOf("") }
    var confirmation by remember(sheet) { mutableStateOf("") }
    var passwordRejected by remember(sheet) { mutableStateOf(false) }
    val verifiesEmail = sheet in setOf(AccountSheet.REGISTER, AccountSheet.BIND_EMAIL, AccountSheet.RECOVER)
    val needsPassword = sheet in setOf(
        AccountSheet.LOGIN, AccountSheet.REGISTER, AccountSheet.BIND_EMAIL, AccountSheet.CHANGE_USERNAME, AccountSheet.CHANGE_PASSWORD,
    )
    val requiresCurrentPassword = sheet in setOf(AccountSheet.BIND_EMAIL, AccountSheet.CHANGE_USERNAME, AccountSheet.CHANGE_PASSWORD)
    val needsNewPassword = sheet == AccountSheet.CHANGE_PASSWORD || sheet == AccountSheet.RECOVER && resetPassword
    val needsFirst = sheet !in setOf(AccountSheet.BIND_EMAIL, AccountSheet.RECOVER, AccountSheet.CHANGE_PASSWORD)
    LaunchedEffect(cooldownUntil) {
        while (true) {
            remainingSeconds = ((cooldownUntil - SystemClock.elapsedRealtime() + 999) / 1_000).toInt().coerceAtLeast(0)
            if (remainingSeconds == 0) break
            delay(1_000)
        }
    }
    val title = accountSheetTitle(sheet)
    val field = when (sheet) {
        AccountSheet.LOGIN -> R.string.kiyori_account_login_identifier
        AccountSheet.REDEEM -> R.string.kiyori_account_code
        AccountSheet.MIGRATE -> R.string.kiyori_account_reason
        AccountSheet.NICKNAME -> R.string.kiyori_account_nickname
        AccountSheet.CHANGE_USERNAME -> R.string.kiyori_account_new_username
        else -> R.string.kiyori_account_username
    }
    val limit = when (sheet) {
        AccountSheet.MIGRATE -> 256
        AccountSheet.LOGIN -> 254
        else -> 64
    }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            // Dialog 窗口已按 IME 缩小；正文再次添加 imePadding 会挤出空白并裁掉密码和操作区。
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sheet == AccountSheet.REGISTER) Text(stringResource(R.string.kiyori_account_privacy), style = MaterialTheme.typography.bodySmall)
                if (sheet == AccountSheet.RECOVER) Text(stringResource(R.string.kiyori_account_recovery_hint), style = MaterialTheme.typography.bodySmall)
                if (sheet == AccountSheet.REDEEM) Text(stringResource(R.string.kiyori_account_redemption_hint), style = MaterialTheme.typography.bodySmall)
                if (sheet == AccountSheet.MIGRATE) Text(stringResource(R.string.kiyori_account_migrate_info), style = MaterialTheme.typography.bodySmall)
                if (needsFirst) {
                    KiyoriOutlinedTextField(
                        value = first,
                        onValueChange = { raw ->
                            val bounded = raw.take(limit)
                            first = if (sheet == AccountSheet.REDEEM) bounded.uppercase(Locale.ROOT) else bounded
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(field)) },
                        enabled = !busy,
                        singleLine = true,
                        trailingIcon = if (sheet == AccountSheet.REDEEM) {
                            {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val pasted = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                        if (!pasted.isNullOrBlank()) first = pasted.uppercase(Locale.ROOT).take(limit)
                                    },
                                ) {
                                    Text(stringResource(R.string.kiyori_account_paste))
                                }
                            }
                        } else null,
                    )
                }
                if (verifiesEmail) {
                    KiyoriOutlinedTextField(
                        email, { email = it.take(254); code = "" },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.kiyori_account_email)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true, enabled = !busy,
                    )
                    TextButton(
                        enabled = !busy && remainingSeconds == 0 && email.contains('@'),
                        onClick = {
                            onSendCode(email) {
                                code = ""
                                remainingSeconds = 60
                                cooldownUntil = SystemClock.elapsedRealtime() + 60_000
                            }
                        },
                    ) {
                        Text(
                            if (remainingSeconds == 0) stringResource(R.string.kiyori_account_send_email_code)
                            else stringResource(R.string.kiyori_account_resend_email_code, remainingSeconds),
                        )
                    }
                    KiyoriOutlinedTextField(
                        code, { code = it.filter { digit -> digit in '0'..'9' }.take(6) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.kiyori_account_email_code)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, enabled = !busy,
                    )
                }
                if (needsPassword) {
                    AccountPasswordField(
                        value = password,
                        onChange = { password = it; passwordRejected = false },
                        label = if (requiresCurrentPassword) R.string.kiyori_account_current_password else R.string.kiyori_account_password,
                        enabled = !busy,
                        requirement = if (sheet == AccountSheet.REGISTER) R.string.kiyori_account_password_requirement else null,
                        isError = passwordRejected,
                    )
                }
                if (sheet == AccountSheet.RECOVER) {
                    val recoveryToggleLabel = stringResource(R.string.kiyori_account_recover_reset_password)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(recoveryToggleLabel, modifier = Modifier.weight(1f))
                        Switch(
                            checked = resetPassword,
                            onCheckedChange = {
                                resetPassword = it
                                if (!it) {
                                    newPassword = ""
                                    confirmation = ""
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.semantics {
                                contentDescription = recoveryToggleLabel
                            },
                        )
                    }
                }
                if (needsNewPassword) {
                    AccountPasswordField(newPassword, { newPassword = it }, R.string.kiyori_account_new_password, !busy)
                    AccountPasswordStrengthBar(newPassword)
                    AccountPasswordField(confirmation, { confirmation = it }, R.string.kiyori_account_confirm_password, !busy)
                    Text(stringResource(R.string.kiyori_account_password_session_notice), style = MaterialTheme.typography.bodySmall)
                    if (confirmation.isNotEmpty() && newPassword != confirmation) {
                        Text(stringResource(R.string.kiyori_account_password_mismatch), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (sheet == AccountSheet.CHANGE_PASSWORD && newPassword.isNotEmpty() && newPassword == password) {
                        Text(stringResource(R.string.kiyori_account_password_same), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                status?.let { Text(stringResource(accountStatus(it)), style = MaterialTheme.typography.bodySmall) }
            }
        },
        dismissButton = { KiyoriDialogDismissButton(stringResource(R.string.cancel), onDismiss, enabled = !busy) },
        confirmButton = {
            val fieldsReady = (!needsFirst || first.isNotBlank()) &&
                (!needsPassword || password.isNotEmpty()) &&
                (!verifiesEmail || email.contains('@') && code.length == 6) &&
                (!needsNewPassword || accountPasswordMeetsMinimum(newPassword) && newPassword == confirmation) &&
                (sheet != AccountSheet.CHANGE_PASSWORD || password != newPassword)
            KiyoriDialogConfirmButton(
                stringResource(title),
                onClick = {
                    // 填齐即可尝试提交；密码策略失败要在字段旁说明，不能让用户面对无原因的灰按钮。
                    passwordRejected = sheet == AccountSheet.REGISTER && !accountPasswordMeetsMinimum(password)
                    if (!passwordRejected) onSubmit(AccountForm(first, password, email, code, newPassword.takeIf { needsNewPassword }))
                },
                enabled = fieldsReady,
                busy = busy,
            )
        },
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
    )
}

internal fun accountPasswordMeetsMinimum(value: String): Boolean =
    Character.codePointCount(value, 0, value.length) >= 10 && value.toByteArray(Charsets.UTF_8).size <= 512

@Composable
private fun AccountPasswordField(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    enabled: Boolean,
    requirement: Int? = null,
    isError: Boolean = false,
) {
    var visible by remember { mutableStateOf(false) }
    KiyoriOutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(512)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        isError = isError,
        supportingText = requirement?.let { { Text(stringResource(it)) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(enabled = enabled, onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(if (visible) R.string.kiyori_account_hide_password else R.string.kiyori_account_show_password),
                )
            }
        },
    )
}

internal fun formatAccountTime(value: Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(value)

internal fun accountStatus(code: String): Int = when (code) {
    "local_cleanup_unconfirmed" -> R.string.kiyori_account_cleanup_unconfirmed
    "remote_logout_unconfirmed" -> R.string.kiyori_account_logout_unconfirmed
    "logout_pending" -> R.string.kiyori_account_status_logout_pending
    "active_online" -> R.string.kiyori_account_active
    "active_offline" -> R.string.kiyori_account_offline
    "license_missing" -> R.string.kiyori_account_missing
    "license_expired" -> R.string.kiyori_account_expired
    "license_unavailable", "account_blocked" -> R.string.kiyori_account_unavailable
    "device_key_missing", "device_revoked", "invalid_device_proof" -> R.string.kiyori_account_device_error
    "invalid_credentials" -> R.string.kiyori_account_credential_error
    "code_unavailable", "invitation_unavailable" -> R.string.kiyori_account_code_error
    "device_already_bound" -> R.string.kiyori_account_binding_error
    "invalid_ticket", "account_cache_invalid" -> R.string.kiyori_account_invalid_ticket
    "rate_limited" -> R.string.kiyori_account_rate_limit
    "unauthorized", "signed_out" -> R.string.kiyori_account_sign_in_again
    "migration_sent" -> R.string.kiyori_account_sent
    "email_code_sent" -> R.string.kiyori_account_email_code_sent
    "account_created" -> R.string.kiyori_account_created
    "email_bound" -> R.string.kiyori_account_email_bound
    "email_changed" -> R.string.kiyori_account_email_changed
    "invalid_email_code" -> R.string.kiyori_account_email_code_error
    "email_verification_unavailable" -> R.string.kiyori_account_email_unavailable
    "registration_closed" -> R.string.kiyori_account_registration_closed
    "registration_conflict" -> R.string.kiyori_account_registration_conflict
    "username_taken" -> R.string.kiyori_account_username_taken
    "username_changed" -> R.string.kiyori_account_username_changed
    "password_changed" -> R.string.kiyori_account_password_changed
    "username_recovered" -> R.string.kiyori_account_username_recovered
    "password_recovered" -> R.string.kiyori_account_password_recovered
    "invalid_request" -> R.string.kiyori_account_invalid_fields
    "ticket_transfer_pending" -> R.string.kiyori_account_transfer_pending
    "entitlement_refreshed" -> R.string.kiyori_account_refreshed
    "binding_saved" -> R.string.kiyori_account_binding_saved
    "state_conflict" -> R.string.kiyori_account_state_conflict
    "uid_copied" -> R.string.kiyori_account_uid_copied
    "device_renamed" -> R.string.kiyori_account_device_renamed
    "device_revoked_done" -> R.string.kiyori_account_device_revoked_done
    "session_revoked" -> R.string.kiyori_account_session_revoked
    "sessions_others_revoked" -> R.string.kiyori_account_sessions_others_revoked
    else -> R.string.kiyori_account_network_error
}
