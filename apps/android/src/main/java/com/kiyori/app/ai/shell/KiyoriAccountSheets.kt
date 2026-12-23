package com.kiyori.app.ai.shell

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.capability.entitlement.KiyoriEntitlementCatalog
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.accounts.kiyori.AccountActivityEvent
import com.kiyori.platform.accounts.kiyori.AccountCapabilities
import com.kiyori.platform.accounts.kiyori.AccountDevice
import com.kiyori.platform.accounts.kiyori.AccountLicense
import com.kiyori.platform.accounts.kiyori.AccountSession
import com.kiyori.platform.accounts.kiyori.AccountView
import com.kiyori.platform.accounts.kiyori.MODEL_TOOL_ENTITLEMENT
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.time.Instant
import kotlinx.coroutines.delay

internal enum class AccountBadgeStyle { SUCCESS, WARNING, ERROR, BRAND, NEUTRAL }

@Composable
internal fun KiyoriConnectedServicesSectionHeader() {
    val colors = LocalKiyoriSettingsColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = stringResource(R.string.kiyori_account_connected_services),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.primaryText,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.kiyori_account_connected_services_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
    }
}

@Composable
internal fun AccountStatusPill(
    text: String,
    style: AccountBadgeStyle,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (style) {
        AccountBadgeStyle.SUCCESS -> scheme.primaryContainer to scheme.onPrimaryContainer
        AccountBadgeStyle.WARNING -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        AccountBadgeStyle.ERROR -> scheme.errorContainer to scheme.onErrorContainer
        AccountBadgeStyle.BRAND -> scheme.secondaryContainer to scheme.onSecondaryContainer
        AccountBadgeStyle.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.pill,
        color = bg,
        contentColor = fg,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val icon = when (style) {
                AccountBadgeStyle.SUCCESS -> Icons.Outlined.CheckCircle
                AccountBadgeStyle.WARNING -> Icons.Outlined.Info
                AccountBadgeStyle.ERROR -> Icons.Outlined.ErrorOutline
                else -> null
            }
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun AccountPasswordStrengthBar(password: String, modifier: Modifier = Modifier) {
    val codePoints = remember(password) { Character.codePointCount(password, 0, password.length) }
    val utf8Bytes = remember(password) { password.toByteArray(Charsets.UTF_8).size }
    val level = remember(password, codePoints, utf8Bytes) {
        when {
            password.isEmpty() -> 0
            utf8Bytes > 512 -> 1
            codePoints < 10 -> 1
            else -> {
                val classes = listOf(
                    password.any { it.isLowerCase() },
                    password.any { it.isUpperCase() },
                    password.any { it.isDigit() },
                    password.any { !it.isLetterOrDigit() },
                ).count { it }
                when {
                    codePoints >= 14 && classes >= 3 -> 4
                    codePoints >= 12 && classes >= 2 -> 3
                    else -> 2
                }
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val activeColor = when (level) {
        1 -> scheme.error
        2 -> scheme.tertiary
        3, 4 -> scheme.primary
        else -> scheme.outlineVariant
    }
    val label = when {
        password.isEmpty() -> stringResource(R.string.kiyori_account_password_requirement)
        utf8Bytes > 512 -> stringResource(R.string.kiyori_account_password_strength_too_long)
        codePoints < 10 -> stringResource(R.string.kiyori_account_password_strength_short, 10 - codePoints)
        level == 2 -> stringResource(R.string.kiyori_account_password_strength_ok)
        level == 3 -> stringResource(R.string.kiyori_account_password_strength_good)
        else -> stringResource(R.string.kiyori_account_password_strength_strong)
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (step in 1..4) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(KiyoriUiShapes.pill)
                        .background(if (level >= step) activeColor else scheme.outlineVariant.copy(alpha = 0.5f)),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (level == 1) scheme.error else scheme.onSurfaceVariant,
            )
            if (password.isNotEmpty()) {
                Text(
                    text = "$codePoints · $utf8Bytes/512 B",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (utf8Bytes > 512) scheme.error else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun AccountPasswordFieldV2(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    requirement: Int? = null,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: () -> Unit = {},
) {
    var visible by remember { mutableStateOf(false) }
    KiyoriOutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(512)) },
        modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        enabled = enabled,
        singleLine = true,
        isError = isError,
        supportingText = requirement?.let { { Text(stringResource(it)) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(
            onNext = { onImeAction() },
            onDone = { onImeAction() },
        ),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(enabled = enabled, onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(
                        if (visible) R.string.kiyori_account_hide_password else R.string.kiyori_account_show_password,
                    ),
                )
            }
        },
        colors = kiyoriSettingsOutlinedTextFieldColors(),
    )
}

/**
 * 沉浸式全屏认证流：无缝承载登录 / 注册 / 找回账号，支持流内切换、实时密码强度评估、
 * 60 秒发码倒计时与系统软键盘顺滑避让。
 */
@Composable
internal fun KiyoriAccountAuthFlowDialog(
    mode: AccountSheet,
    initialLogin: String,
    capabilities: AccountCapabilities?,
    busy: Boolean,
    status: String?,
    onSwitchMode: (AccountSheet) -> Unit,
    onRetryCapabilities: () -> Unit,
    onSendCode: (String, () -> Unit) -> Unit,
    onSubmit: (AccountSheet, AccountForm) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(
            securePolicy = SecureFlagPolicy.SecureOn,
            dismissOnBackPress = !busy,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            val scheme = MaterialTheme.colorScheme
            val focusManager = LocalFocusManager.current

            var identifier by remember(mode, initialLogin) {
                mutableStateOf(if (mode == AccountSheet.LOGIN) initialLogin else "")
            }
            var password by remember(mode) { mutableStateOf("") }
            var confirmPassword by remember(mode) { mutableStateOf("") }
            var email by remember(mode) { mutableStateOf("") }
            var code by remember(mode) { mutableStateOf("") }
            var resetPassword by remember(mode) { mutableStateOf(false) }
            var cooldownUntil by remember(mode) { mutableLongStateOf(0L) }
            var remainingSeconds by remember(mode) { mutableIntStateOf(0) }
            var passwordRejected by remember(mode) { mutableStateOf(false) }

            LaunchedEffect(cooldownUntil) {
                while (true) {
                    remainingSeconds = ((cooldownUntil - SystemClock.elapsedRealtime() + 999) / 1_000)
                        .toInt().coerceAtLeast(0)
                    if (remainingSeconds == 0) break
                    delay(1_000)
                }
            }

            val unavailable = unavailableAccountFeature(mode, capabilities)
            val isSuccessStatus = status in setOf("email_code_sent", "account_created", "username_recovered", "password_recovered")

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = colors.pageBackground,
                contentColor = colors.primaryText,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    // Top bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(scheme.surface)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(enabled = !busy, onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.kiyori_account_close))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.kiyori_account_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (busy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        // Brand header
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
                                    text = stringResource(accountSheetTitle(mode)),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = stringResource(R.string.kiyori_account_hero_tagline),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                        }

                        // Mode segmented tabs
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = scheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().selectableGroup().padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf(
                                    AccountSheet.LOGIN to R.string.kiyori_account_login,
                                    AccountSheet.REGISTER to R.string.kiyori_account_register,
                                    AccountSheet.RECOVER to R.string.kiyori_account_recover,
                                ).forEach { (tab, titleRes) ->
                                    val selected = tab == mode
                                    val reducedMotion = rememberKiyoriReducedMotion()
                                    val tabBg by animateColorAsState(
                                        targetValue = if (selected) scheme.surface else Color.Transparent,
                                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                        label = "authTabBg",
                                    )
                                    val tabTextColor by animateColorAsState(
                                        targetValue = if (selected) colors.accent else colors.secondaryText,
                                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                        label = "authTabText",
                                    )
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(KiyoriUiShapes.small)
                                            .selectable(selected = selected, enabled = !busy, role = Role.Tab) {
                                                if (!selected) onSwitchMode(tab)
                                            },
                                        shape = KiyoriUiShapes.small,
                                        color = tabBg,
                                        shadowElevation = if (selected) 1.dp else 0.dp,
                                    ) {
                                        Box(
                                            modifier = Modifier.heightIn(min = 48.dp).padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = stringResource(titleRes),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = tabTextColor,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Inline feedback banner
                        val bannerReducedMotion = rememberKiyoriReducedMotion()
                        AnimatedVisibility(
                            visible = status != null,
                            enter = KiyoriMotion.panelEnter(bannerReducedMotion),
                            exit = KiyoriMotion.panelExit(bannerReducedMotion),
                        ) {
                            status?.let { codeKey ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.control,
                                    color = if (isSuccessStatus) scheme.primaryContainer else scheme.errorContainer,
                                    contentColor = if (isSuccessStatus) scheme.onPrimaryContainer else scheme.onErrorContainer,
                                ) {
                                    Text(
                                        text = stringResource(accountStatus(codeKey)),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                            .semantics { liveRegion = LiveRegionMode.Polite },
                                    )
                                }
                            }
                        }

                        // Form card
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.card,
                            color = colors.cardBackground,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (unavailable != null) {
                                    Text(
                                        text = stringResource(unavailable),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.primaryText,
                                    )
                                    FilledTonalButton(
                                        enabled = !busy,
                                        onClick = onRetryCapabilities,
                                        shape = KiyoriUiShapes.control,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.kiyori_account_retry_status))
                                    }
                                } else {
                                    when (mode) {
                                        AccountSheet.LOGIN -> {
                                            KiyoriOutlinedTextField(
                                                value = identifier,
                                                onValueChange = { identifier = it.take(254) },
                                                modifier = Modifier.fillMaxWidth(),
                                                label = { Text(stringResource(R.string.kiyori_account_login_identifier)) },
                                                enabled = !busy,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                                            )
                                            AccountPasswordFieldV2(
                                                value = password,
                                                onChange = { password = it },
                                                label = R.string.kiyori_account_password,
                                                enabled = !busy,
                                                imeAction = ImeAction.Done,
                                                onImeAction = {
                                                    if (identifier.isNotBlank() && password.isNotEmpty() && !busy) {
                                                        onSubmit(AccountSheet.LOGIN, AccountForm(identifier, password, "", "", null))
                                                    }
                                                },
                                            )
                                            Button(
                                                enabled = !busy && identifier.isNotBlank() && password.isNotEmpty(),
                                                onClick = { onSubmit(AccountSheet.LOGIN, AccountForm(identifier, password, "", "", null)) },
                                                shape = KiyoriUiShapes.control,
                                                contentPadding = PaddingValues(vertical = 14.dp),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(stringResource(R.string.kiyori_account_login), style = MaterialTheme.typography.titleSmall)
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                TextButton(enabled = !busy, onClick = { onSwitchMode(AccountSheet.RECOVER) }) {
                                                    Text(stringResource(R.string.kiyori_account_switch_to_recover))
                                                }
                                                TextButton(enabled = !busy, onClick = { onSwitchMode(AccountSheet.REGISTER) }) {
                                                    Text(stringResource(R.string.kiyori_account_register))
                                                }
                                            }
                                        }

                                        AccountSheet.REGISTER -> {
                                            KiyoriOutlinedTextField(
                                                value = identifier,
                                                onValueChange = { identifier = it.take(64) },
                                                modifier = Modifier.fillMaxWidth(),
                                                label = { Text(stringResource(R.string.kiyori_account_username)) },
                                                supportingText = { Text(stringResource(R.string.kiyori_account_username_hint)) },
                                                enabled = !busy,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                KiyoriOutlinedTextField(
                                                    value = email,
                                                    onValueChange = { email = it.take(254); code = "" },
                                                    modifier = Modifier.weight(1f),
                                                    label = { Text(stringResource(R.string.kiyori_account_email)) },
                                                    enabled = !busy,
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(
                                                        keyboardType = KeyboardType.Email,
                                                        imeAction = ImeAction.Next,
                                                        autoCorrectEnabled = false,
                                                    ),
                                                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                                                )
                                                FilledTonalButton(
                                                    enabled = !busy && remainingSeconds == 0 && email.contains('@'),
                                                    onClick = {
                                                        onSendCode(email) {
                                                            code = ""
                                                            remainingSeconds = 60
                                                            cooldownUntil = SystemClock.elapsedRealtime() + 60_000
                                                        }
                                                    },
                                                    shape = KiyoriUiShapes.control,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                                                ) {
                                                    Text(
                                                        text = if (remainingSeconds == 0) {
                                                            stringResource(R.string.kiyori_account_send_email_code)
                                                        } else {
                                                            "${remainingSeconds}s"
                                                        },
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            KiyoriOutlinedTextField(
                                                value = code,
                                                onValueChange = { code = it.filter { c -> c in '0'..'9' }.take(6) },
                                                modifier = Modifier.fillMaxWidth(),
                                                label = { Text(stringResource(R.string.kiyori_account_email_code)) },
                                                enabled = !busy,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                                            )
                                            AccountPasswordFieldV2(
                                                value = password,
                                                onChange = { password = it; passwordRejected = false },
                                                label = R.string.kiyori_account_password,
                                                enabled = !busy,
                                                isError = passwordRejected,
                                                imeAction = ImeAction.Next,
                                                onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                                            )
                                            AccountPasswordStrengthBar(password)
                                            AccountPasswordFieldV2(
                                                value = confirmPassword,
                                                onChange = { confirmPassword = it },
                                                label = R.string.kiyori_account_confirm_password,
                                                enabled = !busy,
                                                isError = confirmPassword.isNotEmpty() && confirmPassword != password,
                                                imeAction = ImeAction.Done,
                                            )
                                            if (confirmPassword.isNotEmpty() && confirmPassword != password) {
                                                Text(
                                                    text = stringResource(R.string.kiyori_account_password_mismatch),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.error,
                                                )
                                            }
                                            val ready = identifier.isNotBlank() && email.contains('@') && code.length == 6 &&
                                                password.isNotEmpty() && confirmPassword == password
                                            Button(
                                                enabled = !busy && ready,
                                                onClick = {
                                                    passwordRejected = !accountPasswordMeetsMinimum(password)
                                                    if (!passwordRejected) {
                                                        onSubmit(AccountSheet.REGISTER, AccountForm(identifier, password, email, code, null))
                                                    }
                                                },
                                                shape = KiyoriUiShapes.control,
                                                contentPadding = PaddingValues(vertical = 14.dp),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(stringResource(R.string.kiyori_account_register), style = MaterialTheme.typography.titleSmall)
                                            }
                                            Text(
                                                text = stringResource(R.string.kiyori_account_privacy),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryText,
                                            )
                                        }

                                        else -> {
                                            Text(
                                                text = stringResource(R.string.kiyori_account_recovery_hint),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryText,
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                KiyoriOutlinedTextField(
                                                    value = email,
                                                    onValueChange = { email = it.take(254); code = "" },
                                                    modifier = Modifier.weight(1f),
                                                    label = { Text(stringResource(R.string.kiyori_account_email)) },
                                                    enabled = !busy,
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(
                                                        keyboardType = KeyboardType.Email,
                                                        imeAction = ImeAction.Next,
                                                    ),
                                                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                                                )
                                                FilledTonalButton(
                                                    enabled = !busy && remainingSeconds == 0 && email.contains('@'),
                                                    onClick = {
                                                        onSendCode(email) {
                                                            code = ""
                                                            remainingSeconds = 60
                                                            cooldownUntil = SystemClock.elapsedRealtime() + 60_000
                                                        }
                                                    },
                                                    shape = KiyoriUiShapes.control,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                                                ) {
                                                    Text(
                                                        text = if (remainingSeconds == 0) {
                                                            stringResource(R.string.kiyori_account_send_email_code)
                                                        } else {
                                                            "${remainingSeconds}s"
                                                        },
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            KiyoriOutlinedTextField(
                                                value = code,
                                                onValueChange = { code = it.filter { c -> c in '0'..'9' }.take(6) },
                                                modifier = Modifier.fillMaxWidth(),
                                                label = { Text(stringResource(R.string.kiyori_account_email_code)) },
                                                enabled = !busy,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                                            )
                                            val resetLabel = stringResource(R.string.kiyori_account_recover_reset_password)
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = KiyoriUiShapes.control,
                                                color = colors.pageBackground,
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    Text(
                                                        text = resetLabel,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Switch(
                                                        checked = resetPassword,
                                                        onCheckedChange = {
                                                            resetPassword = it
                                                            if (!it) {
                                                                password = ""
                                                                confirmPassword = ""
                                                            }
                                                        },
                                                        enabled = !busy,
                                                        modifier = Modifier.semantics { contentDescription = resetLabel },
                                                    )
                                                }
                                            }
                                            if (resetPassword) {
                                                AccountPasswordFieldV2(
                                                    value = password,
                                                    onChange = { password = it },
                                                    label = R.string.kiyori_account_new_password,
                                                    enabled = !busy,
                                                    imeAction = ImeAction.Next,
                                                )
                                                AccountPasswordStrengthBar(password)
                                                AccountPasswordFieldV2(
                                                    value = confirmPassword,
                                                    onChange = { confirmPassword = it },
                                                    label = R.string.kiyori_account_confirm_password,
                                                    enabled = !busy,
                                                    isError = confirmPassword.isNotEmpty() && confirmPassword != password,
                                                )
                                                if (confirmPassword.isNotEmpty() && confirmPassword != password) {
                                                    Text(
                                                        text = stringResource(R.string.kiyori_account_password_mismatch),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = scheme.error,
                                                    )
                                                }
                                                Text(
                                                    text = stringResource(R.string.kiyori_account_password_session_notice),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.secondaryText,
                                                )
                                            }
                                            val ready = email.contains('@') && code.length == 6 &&
                                                (!resetPassword || (accountPasswordMeetsMinimum(password) && password == confirmPassword))
                                            Button(
                                                enabled = !busy && ready,
                                                onClick = {
                                                    onSubmit(
                                                        AccountSheet.RECOVER,
                                                        AccountForm("", "", email, code, password.takeIf { resetPassword }),
                                                    )
                                                },
                                                shape = KiyoriUiShapes.control,
                                                contentPadding = PaddingValues(vertical = 14.dp),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(stringResource(R.string.kiyori_account_recover), style = MaterialTheme.typography.titleSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountDrawerHeader(
    title: String,
    subtitle: String,
    busy: Boolean,
    onRefresh: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.primaryText,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
        onRefresh?.let { refresh ->
            IconButton(enabled = !busy, onClick = refresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.refresh))
            }
        }
        IconButton(enabled = !busy, onClick = onClose) {
            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.kiyori_account_close))
        }
    }
    if (busy) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    } else {
        HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountEntitlementsDrawer(
    view: AccountView,
    capabilities: AccountCapabilities?,
    licenses: List<AccountLicense>?,
    moduleNames: Map<String, String> = emptyMap(),
    busy: Boolean,
    status: String?,
    onRefresh: () -> Unit,
    onBind: (AccountLicense) -> Unit,
    onUnbind: (AccountLicense) -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.85f,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            val scheme = MaterialTheme.colorScheme
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                AccountDrawerHeader(
                    title = stringResource(R.string.kiyori_account_details),
                    subtitle = stringResource(R.string.kiyori_account_details_summary),
                    busy = busy,
                    onRefresh = if (capabilities?.selfServiceBindings == true) onRefresh else null,
                    onClose = dismissDrawer,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    status?.let { code ->
                        item("status") {
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = if (code == "binding_saved" || code == "entitlement_refreshed") {
                                    scheme.primaryContainer
                                } else {
                                    scheme.errorContainer
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(accountStatus(code)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                    item("local_summary") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.card,
                            color = colors.pageBackground,
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = view.plan ?: stringResource(R.string.kiyori_account_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    AccountStatusPill(
                                        text = stringResource(accountStatus(view.state)),
                                        style = accountStateBadgeStyle(view.state),
                                    )
                                }
                                view.offlineUntil?.let { until ->
                                    val remainingSecs = (until - Instant.now().epochSecond).coerceAtLeast(0L)
                                    val remainingText = if (remainingSecs > 0L) {
                                        val totalMins = ((remainingSecs + 59) / 60).toInt()
                                        val hours = totalMins / 60
                                        val mins = totalMins % 60
                                        if (hours > 0) {
                                            stringResource(R.string.kiyori_account_remaining_hours_mins, hours, mins)
                                        } else {
                                            stringResource(R.string.kiyori_account_remaining_mins, mins.coerceAtLeast(1))
                                        }
                                    } else {
                                        null
                                    }
                                    val expiryLine = stringResource(
                                        R.string.kiyori_account_offline_until,
                                        formatAccountTime(Instant.ofEpochSecond(until)),
                                    )
                                    Text(
                                        text = listOfNotNull(expiryLine, remainingText).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                    )
                                }
                                if (view.modules.isNotEmpty()) {
                                    val activeModuleLabels =
                                        view.modules.sorted().joinToString(" · ") { key ->
                                            KiyoriEntitlementCatalog.resolveDisplayName(key, moduleNames)
                                        }
                                    Text(
                                        text = stringResource(R.string.kiyori_account_modules_label, activeModuleLabels),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.accent,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }

                    if (capabilities?.selfServiceBindings == true) {
                        if (busy && licenses == null) {
                            item("loading") {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        } else if (licenses?.isEmpty() == true) {
                            item("empty") {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.card,
                                    color = colors.pageBackground,
                                ) {
                                    Text(
                                        text = stringResource(R.string.kiyori_account_no_licenses),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.secondaryText,
                                        modifier = Modifier.padding(20.dp),
                                    )
                                }
                            }
                        } else {
                            items(licenses.orEmpty(), key = { it.id }) { license ->
                                val bound = license.deviceId != null
                                val onCurrentDevice = bound && license.deviceId == view.deviceId
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.card,
                                    color = colors.pageBackground,
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = license.plan,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f),
                                            )
                                            AccountStatusPill(
                                                text = stringResource(
                                                    when {
                                                        onCurrentDevice -> R.string.kiyori_account_bound_here
                                                        bound -> R.string.kiyori_account_bound_elsewhere
                                                        else -> R.string.kiyori_account_unbound
                                                    },
                                                ),
                                                style = when {
                                                    onCurrentDevice -> AccountBadgeStyle.SUCCESS
                                                    bound -> AccountBadgeStyle.BRAND
                                                    else -> AccountBadgeStyle.NEUTRAL
                                                },
                                            )
                                        }
                                        val expires = license.expiresAt?.let(::formatAccountTime)
                                            ?: stringResource(R.string.kiyori_account_permanent)
                                        Text(
                                            text = stringResource(R.string.kiyori_account_license_until, expires),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                        if (license.modules.isNotEmpty()) {
                                            val displayModules = license.modules.joinToString(" · ") { key ->
                                                val displayName = KiyoriEntitlementCatalog.resolveDisplayName(key, moduleNames)
                                                if (displayName == key) key else "$displayName ($key)"
                                            }
                                            Text(
                                                text = stringResource(R.string.kiyori_account_modules_label, displayModules),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryText,
                                            )
                                        }
                                        if (license.state == "expired") {
                                            Text(stringResource(R.string.kiyori_account_expired), style = MaterialTheme.typography.bodySmall, color = scheme.error)
                                        }
                                        if (license.state == "suspended" || license.state == "revoked") {
                                            Text(stringResource(R.string.kiyori_account_unavailable), style = MaterialTheme.typography.bodySmall, color = scheme.error)
                                        }
                                        if (license.state == "active" && (onCurrentDevice || !bound)) {
                                            license.availableAt?.let {
                                                Text(
                                                    text = stringResource(R.string.kiyori_account_binding_available_at, formatAccountTime(it)),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.tertiary,
                                                )
                                            }
                                        }
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (license.state == "active" && !onCurrentDevice && view.deviceId != null) {
                                                FilledTonalButton(
                                                    enabled = !busy,
                                                    onClick = { onBind(license) },
                                                    shape = KiyoriUiShapes.control,
                                                ) {
                                                    Text(stringResource(if (bound) R.string.kiyori_account_transfer_device else R.string.kiyori_account_bind_device))
                                                }
                                            }
                                            if (bound && view.deviceId != null) {
                                                OutlinedButton(
                                                    enabled = !busy,
                                                    onClick = { onUnbind(license) },
                                                    shape = KiyoriUiShapes.control,
                                                ) {
                                                    Text(stringResource(R.string.kiyori_account_unbind_device))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (view.plan != null) {
                        item("legacy_plan") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                color = colors.pageBackground,
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(view.plan.orEmpty(), style = MaterialTheme.typography.titleMedium)
                                    val date = view.expiresAt?.let { formatAccountTime(Instant.parse(it)) }
                                        ?: stringResource(R.string.kiyori_account_permanent)
                                    Text(stringResource(R.string.kiyori_account_license_until, date), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    item("privacy") {
                        Text(
                            text = stringResource(R.string.kiyori_account_privacy),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountDevicesDrawer(
    view: AccountView,
    capabilities: AccountCapabilities?,
    devices: List<AccountDevice>?,
    busy: Boolean,
    status: String?,
    onRefresh: () -> Unit,
    onRename: (AccountDevice) -> Unit,
    onRevoke: (AccountDevice) -> Unit,
    onMigrate: (AccountDevice) -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.85f,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            val scheme = MaterialTheme.colorScheme
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                AccountDrawerHeader(
                    title = stringResource(R.string.kiyori_account_devices),
                    subtitle = stringResource(R.string.kiyori_account_devices_summary),
                    busy = busy,
                    onRefresh = onRefresh,
                    onClose = dismissDrawer,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    status?.let { code ->
                        item("status") {
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = if (code in setOf("device_renamed", "device_revoked_done")) {
                                    scheme.primaryContainer
                                } else {
                                    scheme.errorContainer
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(accountStatus(code)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                    if (busy && devices == null) {
                        item("loading") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (devices?.isEmpty() == true) {
                        item("empty") {
                            Text(
                                text = stringResource(R.string.kiyori_account_no_devices),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    } else {
                        val sorted = devices.orEmpty().sortedByDescending { it.id == view.deviceId }
                        items(sorted, key = { it.id }) { device ->
                            val local = device.id == view.deviceId
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                color = colors.pageBackground,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        KiyoriSemanticIconBadge(
                                            imageVector = Icons.Outlined.PhoneAndroid,
                                            tone = when {
                                                device.revoked -> KiyoriSemanticTone.RED
                                                local -> KiyoriSemanticTone.GREEN
                                                else -> KiyoriSemanticTone.BLUE
                                            },
                                            contentDescription = null,
                                            containerSize = 38.dp,
                                            iconSize = 20.dp,
                                            toneIsAuthoritative = true,
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = device.label,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                if (local) {
                                                    AccountStatusPill(stringResource(R.string.kiyori_account_current), AccountBadgeStyle.SUCCESS)
                                                }
                                                if (device.revoked) {
                                                    AccountStatusPill(stringResource(R.string.kiyori_account_device_revoked), AccountBadgeStyle.ERROR)
                                                }
                                                AccountStatusPill(
                                                    text = stringResource(if (device.bound) R.string.kiyori_account_bound else R.string.kiyori_account_device_unbound),
                                                    style = if (device.bound) AccountBadgeStyle.BRAND else AccountBadgeStyle.NEUTRAL,
                                                )
                                            }
                                        }
                                    }
                                    device.lastSeenAt?.let { seen ->
                                        Text(
                                            text = stringResource(R.string.kiyori_account_last_seen, formatAccountTime(seen)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                    if (!device.revoked) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (capabilities?.deviceManagement == true) {
                                                OutlinedButton(
                                                    enabled = !busy,
                                                    onClick = { onRename(device) },
                                                    shape = KiyoriUiShapes.control,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                ) {
                                                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.kiyori_account_device_rename))
                                                }
                                                if (!local) {
                                                    TextButton(
                                                        enabled = !busy,
                                                        onClick = { onRevoke(device) },
                                                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                                                    ) {
                                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(stringResource(R.string.kiyori_account_device_revoke_self))
                                                    }
                                                }
                                            }
                                            if (capabilities?.administratorMigration == true && !local && device.bound && MODEL_TOOL_ENTITLEMENT !in view.modules) {
                                                FilledTonalButton(
                                                    enabled = !busy,
                                                    onClick = { onMigrate(device) },
                                                    shape = KiyoriUiShapes.control,
                                                ) {
                                                    Text(stringResource(R.string.kiyori_account_migrate))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccountSessionsDrawer(
    sessions: List<AccountSession>?,
    busy: Boolean,
    status: String?,
    onRefresh: () -> Unit,
    onRevokeSession: (AccountSession) -> Unit,
    onRevokeOthers: () -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.84f,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            val scheme = MaterialTheme.colorScheme
            val hasOtherSessions = sessions.orEmpty().any { !it.current }
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                AccountDrawerHeader(
                    title = stringResource(R.string.kiyori_account_sessions),
                    subtitle = stringResource(R.string.kiyori_account_sessions_summary),
                    busy = busy,
                    onRefresh = onRefresh,
                    onClose = dismissDrawer,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    status?.let { code ->
                        item("status") {
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = if (code in setOf("session_revoked", "sessions_others_revoked")) {
                                    scheme.primaryContainer
                                } else {
                                    scheme.errorContainer
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(accountStatus(code)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                    if (hasOtherSessions) {
                        item("revoke_others") {
                            OutlinedButton(
                                enabled = !busy,
                                onClick = onRevokeOthers,
                                shape = KiyoriUiShapes.control,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.kiyori_account_session_revoke_others))
                            }
                        }
                    }
                    if (busy && sessions == null) {
                        item("loading") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (sessions?.isEmpty() == true) {
                        item("empty") {
                            Text(
                                text = stringResource(R.string.kiyori_account_no_sessions),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    } else {
                        items(sessions.orEmpty(), key = { it.id }) { session ->
                            val isWeb = session.kind == "web"
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                color = colors.pageBackground,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    KiyoriSemanticIconBadge(
                                        imageVector = if (isWeb) Icons.Outlined.Language else Icons.Outlined.PhoneAndroid,
                                        tone = if (session.current) KiyoriSemanticTone.GREEN else if (isWeb) KiyoriSemanticTone.CYAN else KiyoriSemanticTone.BLUE,
                                        contentDescription = null,
                                        containerSize = 38.dp,
                                        iconSize = 20.dp,
                                        toneIsAuthoritative = true,
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = when {
                                                    isWeb -> stringResource(R.string.kiyori_account_session_web)
                                                    session.deviceName.isNotBlank() -> session.deviceName
                                                    else -> stringResource(R.string.kiyori_account_session_device)
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            if (session.current) {
                                                AccountStatusPill(
                                                    text = stringResource(R.string.kiyori_account_session_current),
                                                    style = AccountBadgeStyle.SUCCESS,
                                                )
                                            }
                                        }
                                        Text(
                                            text = stringResource(R.string.kiyori_account_created_at, formatAccountTime(session.createdAt)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                        Text(
                                            text = stringResource(R.string.kiyori_account_expires_at_short, formatAccountTime(session.expiresAt)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                    if (!session.current) {
                                        TextButton(
                                            enabled = !busy,
                                            onClick = { onRevokeSession(session) },
                                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                                        ) {
                                            Text(stringResource(R.string.kiyori_account_session_revoke))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccountActivityDrawer(
    events: List<AccountActivityEvent>?,
    busy: Boolean,
    status: String?,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.84f,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            val scheme = MaterialTheme.colorScheme
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                AccountDrawerHeader(
                    title = stringResource(R.string.kiyori_account_activity),
                    subtitle = stringResource(R.string.kiyori_account_activity_summary),
                    busy = busy,
                    onRefresh = onRefresh,
                    onClose = dismissDrawer,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    status?.let { code ->
                        item("status") {
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = scheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(accountStatus(code)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                    if (busy && events == null) {
                        item("loading") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (events?.isEmpty() == true) {
                        item("empty") {
                            Text(
                                text = stringResource(R.string.kiyori_account_no_activity),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    } else {
                        items(events.orEmpty(), key = { it.id }) { event ->
                            val (icon, tone) = accountActivityIcon(event.action)
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                color = colors.pageBackground,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    KiyoriSemanticIconBadge(
                                        imageVector = icon,
                                        tone = tone,
                                        contentDescription = null,
                                        containerSize = 36.dp,
                                        iconSize = 18.dp,
                                        toneIsAuthoritative = true,
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = accountActivityTitle(event.action),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = "${formatAccountTime(event.at)} · ${
                                                stringResource(
                                                    if (event.actorKind == "user") R.string.kiyori_account_activity_actor_user
                                                    else R.string.kiyori_account_activity_actor_system,
                                                )
                                            }",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun accountStateBadgeStyle(state: String): AccountBadgeStyle = when (state) {
    "active_online" -> AccountBadgeStyle.SUCCESS
    "active_offline" -> AccountBadgeStyle.BRAND
    "ticket_transfer_pending" -> AccountBadgeStyle.WARNING
    "license_expired", "license_unavailable", "account_blocked", "device_revoked", "device_key_missing", "invalid_ticket" ->
        AccountBadgeStyle.ERROR
    else -> AccountBadgeStyle.NEUTRAL
}

private fun accountActivityIcon(action: String): Pair<ImageVector, KiyoriSemanticTone> = when {
    action.startsWith("user.email") -> Icons.Outlined.Email to KiyoriSemanticTone.GREEN
    action.startsWith("user.password") -> Icons.Outlined.Key to KiyoriSemanticTone.PURPLE
    action.startsWith("device.") -> Icons.Outlined.Devices to KiyoriSemanticTone.BLUE
    action.startsWith("session.") -> Icons.Outlined.Security to KiyoriSemanticTone.ORANGE
    action.startsWith("license.") -> Icons.Outlined.VerifiedUser to KiyoriSemanticTone.GREEN
    else -> Icons.Outlined.History to KiyoriSemanticTone.CYAN
}

private fun accountActivityTitle(action: String): String = when (action) {
    "user.register" -> "注册账号"
    "user.email.bind" -> "绑定安全邮箱"
    "user.email.change" -> "更换安全邮箱"
    "user.username.change" -> "修改用户名"
    "user.password.change" -> "修改登录密码"
    "user.username.recover" -> "邮箱找回用户名"
    "user.password.recover" -> "邮箱重置密码"
    "user.password-reset" -> "运维重置密码"
    "device.register" -> "登记新设备"
    "device.rename" -> "重命名设备"
    "device.revoke" -> "撤销设备"
    "session.revoke" -> "下线单个会话"
    "session.revoke_others" -> "退出其他全部设备"
    "session.reuse" -> "检测到异常重放并保护会话"
    "license.redeem" -> "卡密兑换授权"
    "license.binding.update" -> "变更授权设备绑定"
    "migration.request" -> "提交设备迁移申请"
    "users.block" -> "账号被限制访问"
    "users.unblock" -> "账号恢复正常"
    "users.revoke-sessions" -> "管理员撤销全部会话"
    else -> action
}
