package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.kiyori.platform.accounts.kiyori.AccountRequestException
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.platform.accounts.kiyori.MODEL_TOOL_ENTITLEMENT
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
import org.json.JSONObject

private enum class AccountSheet { LOGIN, REGISTER, REDEEM, DEVICES, MIGRATE, DETAILS, NICKNAME }

@Composable
internal fun KiyoriAccountSection() {
    val context = LocalContext.current
    val owner = remember(context) { KiyoriAccountRepository.getInstance(context) }
    val view by owner.view.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val coroutineScope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf<AccountSheet?>(null) }
    var registration by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var devices by remember { mutableStateOf<List<JSONObject>?>(null) }
    var source by remember { mutableStateOf("") }
    var confirmLogout by remember { mutableStateOf(false) }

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

    LaunchedEffect(owner) {
        owner.initialize()
        if (owner.view.value.configured) {
            try {
                registration = owner.registrationEnabled()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                registration = false
            }
            if (owner.view.value.uid != null) {
                try {
                    owner.refreshEntitlement()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Repository retains the previous verified state on transport failures.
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

    val title = stringResource(R.string.kiyori_account_title)
    val summary = when {
        !view.configured -> stringResource(R.string.kiyori_account_unconfigured)
        view.uid != null -> stringResource(R.string.kiyori_account_uid, view.uid.orEmpty())
        else -> stringResource(R.string.kiyori_account_summary)
    }
    KiyoriSettingsGroupSection(title, summary) {
        if (view.configured && view.uid == null) {
            AccountRow(R.string.kiyori_account_login, enabled = !busy) { result = null; sheet = AccountSheet.LOGIN }
            if (registration) AccountRow(R.string.kiyori_account_register, enabled = !busy) { result = null; sheet = AccountSheet.REGISTER }
        }
        if (view.uid != null) {
            KiyoriSettingsRow(
                title = view.nickname.orEmpty(),
                description = stringResource(accountStatus(view.state)),
                kind = KiyoriSettingsRowKind.NAVIGATION,
                enabled = !busy,
                onClick = { result = null; sheet = AccountSheet.NICKNAME },
            )
            KiyoriSettingsDivider()
            if (view.plan == null) {
                AccountRow(R.string.kiyori_account_redeem, enabled = !busy) { result = null; sheet = AccountSheet.REDEEM }
            }
            AccountRow(R.string.kiyori_account_details, enabled = !busy) { result = null; sheet = AccountSheet.DETAILS }
            AccountRow(R.string.kiyori_account_refresh, enabled = !busy) { perform { owner.refreshEntitlement() } }
            AccountRow(R.string.kiyori_account_devices, enabled = !busy) {
                devices = null
                sheet = AccountSheet.DEVICES
                perform {
                    val array = owner.devices()
                    devices = (0 until array.length()).map(array::getJSONObject)
                }
            }
            AccountRow(R.string.kiyori_account_logout, enabled = !busy) { confirmLogout = true }
        }
        if (sheet == null) result?.let { Text(stringResource(accountStatus(it))) }
    }
    if (confirmLogout) KiyoriConfirmDialog(
        title = stringResource(R.string.kiyori_account_logout),
        message = stringResource(R.string.kiyori_account_logout_message),
        onConfirm = { confirmLogout = false; perform { owner.logout() } },
        onDismiss = { confirmLogout = false },
    )
    val visible = sheet
    if (visible != null) {
        val dismiss = { if (!busy) { sheet = null; result = null } }
        when (visible) {
            AccountSheet.DETAILS, AccountSheet.DEVICES -> KiyoriAlertDialog(
                onDismissRequest = dismiss,
                title = { Text(stringResource(if (visible == AccountSheet.DETAILS) R.string.kiyori_account_details else R.string.kiyori_account_devices)) },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        result?.let { Text(stringResource(accountStatus(it))) }
                        if (visible == AccountSheet.DETAILS) {
                            Text(stringResource(accountStatus(view.state)))
                            if (view.plan != null) {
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
                        } else devices.orEmpty().forEach { device ->
                            val id = device.getString("id")
                            val local = id == view.deviceId
                            val bound = !device.isNull("license_id")
                            val detail = listOfNotNull(
                                if (local) stringResource(R.string.kiyori_account_current) else null,
                                if (bound) stringResource(R.string.kiyori_account_bound) else null,
                                device.optString("last_seen_at").takeIf(String::isNotBlank)?.let { formatAccountTime(Instant.parse(it)) },
                            ).joinToString(" · ")
                            Text(device.getString("label"))
                            Text(detail)
                            if (!local && bound && MODEL_TOOL_ENTITLEMENT !in view.modules) {
                                TextButton(onClick = { source = id; sheet = AccountSheet.MIGRATE; result = null }) {
                                    Text(stringResource(R.string.kiyori_account_migrate))
                                }
                            }
                        }
                    }
                },
                confirmButton = { KiyoriDialogConfirmButton(stringResource(R.string.confirm), onClick = dismiss, enabled = !busy) },
            )
            else -> AccountInputDialog(visible, view.nickname.orEmpty(), busy, result, dismiss) { first, second, third, fourth ->
                perform(if (visible == AccountSheet.MIGRATE) "migration_sent" else null) {
                    when (visible) {
                        AccountSheet.LOGIN -> owner.login(first, second)
                        AccountSheet.REGISTER -> owner.register(first, second, third, fourth)
                        AccountSheet.REDEEM -> owner.redeem(first)
                        AccountSheet.MIGRATE -> owner.requestMigration(source, first)
                        AccountSheet.NICKNAME -> owner.updateNickname(first)
                        else -> error("Unexpected account form")
                    }
                    sheet = null
                }
            }
        }
    }
}

@Composable
private fun AccountRow(title: Int, enabled: Boolean, onClick: () -> Unit) {
    KiyoriSettingsRow(
        title = stringResource(title), description = "", kind = KiyoriSettingsRowKind.NAVIGATION,
        enabled = enabled, onClick = onClick,
    )
}

@Composable
private fun AccountInputDialog(
    sheet: AccountSheet,
    nickname: String,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (String, String, String, String) -> Unit,
) {
    var first by remember(sheet) { mutableStateOf(if (sheet == AccountSheet.NICKNAME) nickname else "") }
    var password by remember(sheet) { mutableStateOf("") }
    var name by remember(sheet) { mutableStateOf("") }
    var invite by remember(sheet) { mutableStateOf("") }
    var showPassword by remember(sheet) { mutableStateOf(false) }
    val authenticating = sheet == AccountSheet.LOGIN || sheet == AccountSheet.REGISTER
    val title = when (sheet) {
        AccountSheet.LOGIN -> R.string.kiyori_account_login
        AccountSheet.REGISTER -> R.string.kiyori_account_register
        AccountSheet.REDEEM -> R.string.kiyori_account_redeem
        AccountSheet.MIGRATE -> R.string.kiyori_account_migrate
        else -> R.string.kiyori_account_nickname
    }
    val field = when (sheet) {
        AccountSheet.REDEEM -> R.string.kiyori_account_code
        AccountSheet.MIGRATE -> R.string.kiyori_account_reason
        AccountSheet.NICKNAME -> R.string.kiyori_account_nickname
        else -> R.string.kiyori_account_username
    }
    val limit = if (sheet == AccountSheet.MIGRATE) 256 else 64
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.imePadding().heightIn(max = 430.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (authenticating) Text(stringResource(R.string.kiyori_account_privacy))
                if (sheet == AccountSheet.REDEEM) Text(stringResource(R.string.kiyori_account_redemption_hint))
                if (sheet == AccountSheet.MIGRATE) Text(stringResource(R.string.kiyori_account_migrate_info))
                KiyoriOutlinedTextField(first, { first = it.take(limit) }, label = { Text(stringResource(field)) }, enabled = !busy, singleLine = true)
                if (authenticating) {
                    KiyoriOutlinedTextField(
                        password, { password = it.take(512) }, label = { Text(stringResource(R.string.kiyori_account_password)) },
                        enabled = !busy, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showPassword = !showPassword }) {
                                Text(stringResource(if (showPassword) R.string.kiyori_account_hide_password else R.string.kiyori_account_show_password))
                            }
                        },
                    )
                }
                if (sheet == AccountSheet.REGISTER) {
                    KiyoriOutlinedTextField(name, { name = it.take(64) }, label = { Text(stringResource(R.string.kiyori_account_nickname)) }, singleLine = true, enabled = !busy)
                    KiyoriOutlinedTextField(invite, { invite = it.take(43) }, label = { Text(stringResource(R.string.kiyori_account_invite)) }, singleLine = true, enabled = !busy)
                }
                error?.let { Text(stringResource(accountStatus(it))) }
            }
        },
        dismissButton = { KiyoriDialogDismissButton(stringResource(R.string.cancel), onDismiss, enabled = !busy) },
        confirmButton = {
            val fieldsReady = first.isNotBlank() && (!authenticating || password.isNotEmpty()) &&
                (sheet != AccountSheet.REGISTER || name.isNotBlank() && invite.length == 43 && password.length >= 12)
            KiyoriDialogConfirmButton(
                stringResource(title), onClick = { onSubmit(first, password, name, invite) }, enabled = fieldsReady, busy = busy,
            )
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
    else -> R.string.kiyori_account_network_error
}
