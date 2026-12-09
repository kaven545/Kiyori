package com.kiyori.app.ai.shell

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.kiyori.platform.accounts.kiyori.AccountRequestException
import com.kiyori.platform.accounts.kiyori.AccountCapabilities
import com.kiyori.platform.accounts.kiyori.AccountDevice
import com.kiyori.platform.accounts.kiyori.AccountLicense
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.platform.accounts.kiyori.MODEL_TOOL_ENTITLEMENT
import com.kiyori.platform.accounts.kiyori.RegistrationAvailability
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class AccountSheet {
    LOGIN, REGISTER, RECOVER, BIND_EMAIL, CHANGE_USERNAME, CHANGE_PASSWORD, REDEEM, DEVICES, MIGRATE, DETAILS, NICKNAME
}

internal data class AccountForm(
    val first: String,
    val password: String,
    val email: String,
    val code: String,
    val newPassword: String?,
)

private data class BindingConfirmation(val license: AccountLicense, val bind: Boolean)

@Composable
internal fun KiyoriAccountSection() {
    val context = LocalContext.current
    val owner = remember(context) { KiyoriAccountRepository.getInstance(context) }
    val view by owner.view.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val coroutineScope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf<AccountSheet?>(null) }
    var capabilities by remember { mutableStateOf<AccountCapabilities?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var devices by remember { mutableStateOf<List<AccountDevice>?>(null) }
    var licenses by remember { mutableStateOf<List<AccountLicense>?>(null) }
    var source by remember { mutableStateOf("") }
    var loginPrefill by remember { mutableStateOf("") }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmBinding by remember { mutableStateOf<BindingConfirmation?>(null) }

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
        refreshAccountCapabilities(target)
    }

    LaunchedEffect(owner) {
        owner.initialize()
        if (owner.view.value.configured) {
            try {
                capabilities = owner.capabilities()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                capabilities = null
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
    LaunchedEffect(owner, lifecycle, view.offlineUntil) {
        if (view.offlineUntil == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                owner.refreshLocalState()
                delay(15_000)
            }
        }
    }

    fun loadDevices() = perform {
        devices = owner.devices()
    }

    val signedIn = view.uid != null
    Column(Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (signedIn) Text(stringResource(R.string.kiyori_account_title), style = MaterialTheme.typography.labelLarge)
                Text(
                    text = view.nickname?.takeIf { it.isNotBlank() } ?: view.username ?: stringResource(R.string.kiyori_account_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                if (signedIn) {
                    SelectionContainer { Text(stringResource(R.string.kiyori_account_uid, view.uid.orEmpty())) }
                    Text(listOfNotNull(view.plan, stringResource(accountStatus(view.state))).joinToString(" · "))
                } else {
                    Text(stringResource(if (view.configured) R.string.kiyori_account_summary else R.string.kiyori_account_unconfigured))
                    if (view.configured) {
                        Button(enabled = !busy, onClick = { loginPrefill = ""; result = null; sheet = AccountSheet.LOGIN }) {
                            Text(stringResource(R.string.kiyori_account_login))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(enabled = !busy, onClick = { openAccountForm(AccountSheet.REGISTER) }) {
                                Text(stringResource(R.string.kiyori_account_register))
                            }
                            TextButton(enabled = !busy, onClick = { openAccountForm(AccountSheet.RECOVER) }) {
                                Text(stringResource(R.string.kiyori_account_recover))
                            }
                        }
                    }
                }
                if (sheet == null) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    result?.let {
                        Text(stringResource(accountStatus(it)), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
            }
        }
        if (signedIn) {
            KiyoriSettingsGroupSection(stringResource(R.string.kiyori_account_access_group), "") {
                if (view.plan == null && view.state != "ticket_transfer_pending") {
                    AccountRow(R.string.kiyori_account_redeem, enabled = !busy) { result = null; sheet = AccountSheet.REDEEM }
                }
                AccountRow(R.string.kiyori_account_details, enabled = !busy) {
                    result = null
                    licenses = null
                    sheet = AccountSheet.DETAILS
                    if (capabilities?.selfServiceBindings == true) perform { licenses = owner.licenses() }
                }
                AccountRow(R.string.kiyori_account_devices, enabled = !busy) {
                    devices = null
                    sheet = AccountSheet.DEVICES
                    loadDevices()
                }
                AccountRow(R.string.kiyori_account_refresh, enabled = !busy) {
                    perform("entitlement_refreshed") { owner.refreshEntitlement() }
                }
            }
            KiyoriSettingsGroupSection(stringResource(R.string.kiyori_account_security_group), "") {
                AccountRow(R.string.kiyori_account_nickname, !busy, view.nickname.orEmpty()) { result = null; sheet = AccountSheet.NICKNAME }
                AccountRow(R.string.kiyori_account_change_username, !busy, view.username.orEmpty()) { openAccountForm(AccountSheet.CHANGE_USERNAME) }
                AccountRow(R.string.kiyori_account_change_password, !busy) { openAccountForm(AccountSheet.CHANGE_PASSWORD) }
                val email = view.email
                if (email != null) {
                    SelectionContainer {
                        Text(stringResource(R.string.kiyori_account_verified_email, email), Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                    }
                } else if (capabilities?.emailBinding == true) {
                    AccountRow(R.string.kiyori_account_bind_email, !busy) { result = null; sheet = AccountSheet.BIND_EMAIL }
                }
                KiyoriSettingsDivider()
                AccountRow(R.string.kiyori_account_logout, enabled = !busy) { confirmLogout = true }
            }
        }
    }
    if (confirmLogout) KiyoriConfirmDialog(
        title = stringResource(R.string.kiyori_account_logout),
        message = stringResource(R.string.kiyori_account_logout_message),
        onConfirm = { confirmLogout = false; perform { owner.logout() } },
        onDismiss = { confirmLogout = false },
    )
    confirmBinding?.let { change ->
        KiyoriConfirmDialog(
            title = stringResource(if (change.bind) R.string.kiyori_account_bind_device else R.string.kiyori_account_unbind_device),
            message = stringResource(
                if (change.bind) R.string.kiyori_account_bind_device_message else R.string.kiyori_account_unbind_device_message,
                change.license.plan,
            ),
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
    val visible = sheet
    if (visible != null && confirmBinding == null) {
        val dismiss = { if (!busy) { sheet = null; result = null } }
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
        when (visible) {
            AccountSheet.DETAILS, AccountSheet.DEVICES -> KiyoriAlertDialog(
                onDismissRequest = dismiss,
                title = { Text(stringResource(if (visible == AccountSheet.DETAILS) R.string.kiyori_account_details else R.string.kiyori_account_devices)) },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        result?.let { Text(stringResource(accountStatus(it))) }
                        if (visible == AccountSheet.DETAILS) {
                            Text(stringResource(accountStatus(view.state)))
                            if (capabilities?.selfServiceBindings == true) {
                                view.offlineUntil?.let {
                                    Text(stringResource(R.string.kiyori_account_offline_until, formatAccountTime(Instant.ofEpochSecond(it))))
                                }
                                when {
                                    busy -> CircularProgressIndicator()
                                    licenses?.isEmpty() == true -> Text(stringResource(R.string.kiyori_account_no_licenses))
                                }
                                licenses.orEmpty().forEach { license ->
                                    AccountLicenseEntry(
                                        license = license,
                                        currentDevice = view.deviceId,
                                        busy = busy,
                                        onBind = { confirmBinding = BindingConfirmation(license, true) },
                                        onUnbind = { confirmBinding = BindingConfirmation(license, false) },
                                    )
                                }
                                TextButton(enabled = !busy, onClick = { perform { licenses = owner.licenses() } }) {
                                    Text(stringResource(R.string.kiyori_account_reload_licenses))
                                }
                            } else if (view.plan != null) {
                                Text(view.plan.orEmpty())
                                val date = view.expiresAt?.let { formatAccountTime(Instant.parse(it)) }
                                    ?: stringResource(R.string.kiyori_account_permanent)
                                Text(stringResource(R.string.kiyori_account_license_until, date))
                                view.offlineUntil?.let { Text(stringResource(R.string.kiyori_account_offline_until, formatAccountTime(Instant.ofEpochSecond(it)))) }
                                if (MODEL_TOOL_ENTITLEMENT in view.modules) Text(stringResource(R.string.kiyori_account_model))
                            }
                            Text(stringResource(R.string.kiyori_account_privacy))
                        } else if (busy) {
                            CircularProgressIndicator()
                        } else if (devices?.isEmpty() == true) {
                            Text(stringResource(R.string.kiyori_account_no_devices))
                        } else devices.orEmpty().sortedByDescending { it.id == view.deviceId }.forEach { device ->
                            val local = device.id == view.deviceId
                            val detail = listOfNotNull(
                                if (local) stringResource(R.string.kiyori_account_current) else null,
                                if (device.revoked) stringResource(R.string.kiyori_account_device_revoked) else null,
                                stringResource(if (device.bound) R.string.kiyori_account_bound else R.string.kiyori_account_device_unbound),
                            ).joinToString(" · ")
                            KiyoriSettingsDivider()
                            Text(device.label, style = MaterialTheme.typography.titleMedium)
                            Text(detail)
                            device.lastSeenAt?.let {
                                Text(stringResource(R.string.kiyori_account_last_seen, formatAccountTime(it)), style = MaterialTheme.typography.bodySmall)
                            }
                            if (capabilities?.administratorMigration == true && !local && device.bound && MODEL_TOOL_ENTITLEMENT !in view.modules) {
                                TextButton(onClick = { source = device.id; sheet = AccountSheet.MIGRATE; result = null }) {
                                    Text(stringResource(R.string.kiyori_account_migrate))
                                }
                            }
                        }
                        if (visible == AccountSheet.DEVICES && !busy) {
                            TextButton(onClick = ::loadDevices) { Text(stringResource(R.string.kiyori_account_reload_devices)) }
                        }
                    }
                },
                confirmButton = { KiyoriDialogConfirmButton(stringResource(R.string.confirm), onClick = dismiss, enabled = !busy) },
            )
            else -> AccountInputDialog(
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
                val success = when (visible) {
                    AccountSheet.MIGRATE -> "migration_sent"
                    AccountSheet.REGISTER -> "account_created"
                    AccountSheet.BIND_EMAIL -> "email_bound"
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
                    }
                    sheet = when (visible) {
                        AccountSheet.REGISTER, AccountSheet.RECOVER, AccountSheet.CHANGE_PASSWORD -> AccountSheet.LOGIN
                        else -> null
                    }
                }
            }
        }
    }
}

private fun unavailableAccountFeature(sheet: AccountSheet, capabilities: AccountCapabilities?): Int? = when (sheet) {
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

private fun accountSheetTitle(sheet: AccountSheet): Int = when (sheet) {
    AccountSheet.LOGIN -> R.string.kiyori_account_login
    AccountSheet.REGISTER -> R.string.kiyori_account_register
    AccountSheet.RECOVER -> R.string.kiyori_account_recover
    AccountSheet.BIND_EMAIL -> R.string.kiyori_account_bind_email
    AccountSheet.CHANGE_USERNAME -> R.string.kiyori_account_change_username
    AccountSheet.CHANGE_PASSWORD -> R.string.kiyori_account_change_password
    AccountSheet.REDEEM -> R.string.kiyori_account_redeem
    AccountSheet.DEVICES -> R.string.kiyori_account_devices
    AccountSheet.MIGRATE -> R.string.kiyori_account_migrate
    AccountSheet.DETAILS -> R.string.kiyori_account_details
    AccountSheet.NICKNAME -> R.string.kiyori_account_nickname
}

@Composable
private fun AccountLicenseEntry(
    license: AccountLicense,
    currentDevice: String?,
    busy: Boolean,
    onBind: () -> Unit,
    onUnbind: () -> Unit,
) {
    val bound = license.deviceId != null
    val onCurrentDevice = bound && license.deviceId == currentDevice
    KiyoriSettingsDivider()
    Text(license.plan)
    val binding = when {
        onCurrentDevice -> R.string.kiyori_account_bound_here
        bound -> R.string.kiyori_account_bound_elsewhere
        else -> R.string.kiyori_account_unbound
    }
    Text(stringResource(binding))
    val expires = license.expiresAt?.let(::formatAccountTime) ?: stringResource(R.string.kiyori_account_permanent)
    Text(stringResource(R.string.kiyori_account_license_until, expires))
    if (license.state == "expired") Text(stringResource(R.string.kiyori_account_expired))
    if (license.state == "suspended" || license.state == "revoked") Text(stringResource(R.string.kiyori_account_unavailable))
    if (license.state == "active" && (onCurrentDevice || !bound)) {
        license.availableAt?.let {
            Text(stringResource(R.string.kiyori_account_binding_available_at, formatAccountTime(it)))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (license.state == "active" && !onCurrentDevice && currentDevice != null) {
            TextButton(enabled = !busy, onClick = onBind) {
                Text(stringResource(if (bound) R.string.kiyori_account_transfer_device else R.string.kiyori_account_bind_device))
            }
        }
        if (bound && currentDevice != null) {
            TextButton(enabled = !busy, onClick = onUnbind) { Text(stringResource(R.string.kiyori_account_unbind_device)) }
        }
    }
}

@Composable
private fun AccountRow(title: Int, enabled: Boolean, description: String = "", onClick: () -> Unit) {
    KiyoriSettingsRow(
        title = stringResource(title), description = description, kind = KiyoriSettingsRowKind.NAVIGATION,
        enabled = enabled, onClick = onClick,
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
    var first by remember(sheet, initialValue) {
        mutableStateOf(if (sheet in setOf(AccountSheet.NICKNAME, AccountSheet.LOGIN, AccountSheet.CHANGE_USERNAME)) initialValue else "")
    }
    var password by remember(sheet) { mutableStateOf("") }
    var email by remember(sheet) { mutableStateOf("") }
    var code by remember(sheet) { mutableStateOf("") }
    var cooldownUntil by remember(sheet) { mutableStateOf(0L) }
    var remainingSeconds by remember(sheet) { mutableStateOf(0) }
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
                if (sheet == AccountSheet.REGISTER) Text(stringResource(R.string.kiyori_account_privacy))
                if (sheet == AccountSheet.RECOVER) Text(stringResource(R.string.kiyori_account_recovery_hint))
                if (sheet == AccountSheet.REDEEM) Text(stringResource(R.string.kiyori_account_redemption_hint))
                if (sheet == AccountSheet.MIGRATE) Text(stringResource(R.string.kiyori_account_migrate_info))
                if (needsFirst) {
                    KiyoriOutlinedTextField(first, { first = it.take(limit) }, label = { Text(stringResource(field)) }, enabled = !busy, singleLine = true)
                }
                if (verifiesEmail) {
                    KiyoriOutlinedTextField(
                        email, { email = it.take(254); code = "" },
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
                        Text(if (remainingSeconds == 0) stringResource(R.string.kiyori_account_send_email_code)
                        else stringResource(R.string.kiyori_account_resend_email_code, remainingSeconds))
                    }
                    KiyoriOutlinedTextField(
                        code, { code = it.filter { digit -> digit in '0'..'9' }.take(6) },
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
                    AccountPasswordField(confirmation, { confirmation = it }, R.string.kiyori_account_confirm_password, !busy)
                    Text(stringResource(R.string.kiyori_account_password_requirement))
                    Text(stringResource(R.string.kiyori_account_password_session_notice))
                    if (confirmation.isNotEmpty() && newPassword != confirmation) {
                        Text(stringResource(R.string.kiyori_account_password_mismatch))
                    }
                    if (sheet == AccountSheet.CHANGE_PASSWORD && newPassword.isNotEmpty() && newPassword == password) {
                        Text(stringResource(R.string.kiyori_account_password_same))
                    }
                }
                status?.let { Text(stringResource(accountStatus(it))) }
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

private fun accountPasswordMeetsMinimum(value: String): Boolean =
    Character.codePointCount(value, 0, value.length) >= 12 && value.toByteArray(Charsets.UTF_8).size <= 512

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
        value, { onChange(it.take(512)) }, label = { Text(stringResource(label)) },
        enabled = enabled, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        isError = isError,
        supportingText = requirement?.let { { Text(stringResource(it)) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(enabled = enabled, onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.kiyori_account_hide_password else R.string.kiyori_account_show_password))
            }
        },
    )
}

private fun formatAccountTime(value: Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(value)

private fun accountStatus(code: String): Int = when (code) {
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
    else -> R.string.kiyori_account_network_error
}
