package com.kiyori.feature.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.browser.browser.WebSessionSiteUserAgentRule
import com.kiyori.runtime.browser.browser.WebSessionUserAgentMode
import com.kiyori.runtime.browser.browser.extractWebSessionUserAgentHost
import com.kiyori.runtime.browser.browser.normalizeWebSessionUserAgentDomain
import com.kiyori.runtime.browser.browser.resolveWebSessionPresetUserAgent
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSheetNavigator
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.rememberKiyoriSheetBackStack

private enum class UserAgentDialogPage {
    CHOOSER,
    CUSTOM_GLOBAL,
    CUSTOM_SITE,
}

private enum class UserAgentChoice {
    ANDROID,
    PC_DESKTOP,
    IPHONE,
    SYMBIAN_WAP,
    CUSTOM_GLOBAL,
    CUSTOM_SITE,
}

@Composable
internal fun WebSessionBrowserUserAgentDialog(
    globalMode: WebSessionUserAgentMode,
    customGlobalUserAgent: String,
    currentUrl: String,
    activeSiteRule: WebSessionSiteUserAgentRule?,
    onSelectGlobalMode: (WebSessionUserAgentMode) -> Unit,
    onSaveCustomGlobalUserAgent: (String) -> Unit,
    onSaveSiteUserAgentRule: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentHost = remember(currentUrl) { extractWebSessionUserAgentHost(currentUrl).orEmpty() }
    val backStack = rememberKiyoriSheetBackStack(UserAgentDialogPage.CHOOSER)
    var siteUnavailableVisible by rememberSaveable { mutableStateOf(false) }
    var customGlobalDraft by rememberSaveable(customGlobalUserAgent) {
        mutableStateOf(customGlobalUserAgent)
    }
    var siteDomainDraft by rememberSaveable(currentHost, activeSiteRule?.domain) {
        mutableStateOf(activeSiteRule?.domain ?: currentHost)
    }
    var siteUserAgentDraft by rememberSaveable(currentHost, activeSiteRule?.userAgent) {
        mutableStateOf(activeSiteRule?.userAgent.orEmpty())
    }
    val selectedChoice =
        activeSiteRule?.let { UserAgentChoice.CUSTOM_SITE }
            ?: globalMode.toUserAgentChoice()

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
    ) { dismissDrawer ->
        KiyoriSheetNavigator(
            backStack = backStack,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { currentPage ->
            when (currentPage) {
                UserAgentDialogPage.CHOOSER ->
                    UserAgentChooserSheet(
                        selectedChoice = selectedChoice,
                        currentHost = currentHost,
                        customGlobalUserAgent = customGlobalUserAgent,
                        activeSiteRule = activeSiteRule,
                        siteUnavailableVisible = siteUnavailableVisible,
                        onSelect = { choice ->
                            when (choice) {
                                UserAgentChoice.ANDROID -> {
                                    siteUnavailableVisible = false
                                    onSelectGlobalMode(WebSessionUserAgentMode.ANDROID)
                                }
                                UserAgentChoice.PC_DESKTOP -> {
                                    siteUnavailableVisible = false
                                    onSelectGlobalMode(WebSessionUserAgentMode.PC_DESKTOP)
                                }
                                UserAgentChoice.IPHONE -> {
                                    siteUnavailableVisible = false
                                    onSelectGlobalMode(WebSessionUserAgentMode.IPHONE)
                                }
                                UserAgentChoice.SYMBIAN_WAP -> {
                                    siteUnavailableVisible = false
                                    onSelectGlobalMode(WebSessionUserAgentMode.SYMBIAN_WAP)
                                }
                                UserAgentChoice.CUSTOM_GLOBAL -> {
                                    siteUnavailableVisible = false
                                    backStack.push(UserAgentDialogPage.CUSTOM_GLOBAL)
                                }
                                UserAgentChoice.CUSTOM_SITE -> {
                                    if (currentHost.isBlank()) {
                                        siteUnavailableVisible = true
                                    } else {
                                        siteUnavailableVisible = false
                                        backStack.push(UserAgentDialogPage.CUSTOM_SITE)
                                    }
                                }
                            }
                        },
                        onResetDefault = {
                            siteUnavailableVisible = false
                            if (activeSiteRule != null && currentHost.isNotBlank()) {
                                onSaveSiteUserAgentRule(activeSiteRule.domain, "")
                            } else {
                                onSelectGlobalMode(WebSessionUserAgentMode.ANDROID)
                            }
                        },
                        onClose = dismissDrawer,
                    )

                UserAgentDialogPage.CUSTOM_GLOBAL ->
                    CustomGlobalUserAgentSheet(
                        value = customGlobalDraft,
                        onValueChange = { customGlobalDraft = it },
                        onCancel = { backStack.pop() },
                        onClose = dismissDrawer,
                        onConfirm = { onSaveCustomGlobalUserAgent(customGlobalDraft.trim()) },
                    )

                UserAgentDialogPage.CUSTOM_SITE ->
                    CustomSiteUserAgentSheet(
                        currentHost = currentHost,
                        domain = siteDomainDraft,
                        userAgent = siteUserAgentDraft,
                        onDomainChange = { siteDomainDraft = it },
                        onUserAgentChange = { siteUserAgentDraft = it },
                        onUseCurrentHost = { siteDomainDraft = currentHost },
                        onCancel = { backStack.pop() },
                        onClose = dismissDrawer,
                        onConfirm = {
                            onSaveSiteUserAgentRule(siteDomainDraft, siteUserAgentDraft.trim())
                        },
                    )
            }
        }
    }
}

@Composable
private fun UserAgentChooserSheet(
    selectedChoice: UserAgentChoice,
    currentHost: String,
    customGlobalUserAgent: String,
    activeSiteRule: WebSessionSiteUserAgentRule?,
    siteUnavailableVisible: Boolean,
    onSelect: (UserAgentChoice) -> Unit,
    onResetDefault: () -> Unit,
    onClose: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val identityColors = WebSessionBrowserMenuTone.USER_AGENT.resolveColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val presetChoices = remember {
        listOf(
            UserAgentChoice.ANDROID,
            UserAgentChoice.PC_DESKTOP,
            UserAgentChoice.IPHONE,
            UserAgentChoice.SYMBIAN_WAP,
        )
    }
    val customChoices = remember {
        listOf(
            UserAgentChoice.CUSTOM_GLOBAL,
            UserAgentChoice.CUSTOM_SITE,
        )
    }
    val canReset = selectedChoice != UserAgentChoice.ANDROID

    Column(modifier = Modifier.fillMaxSize()) {
        KiyoriDrawerScaffold(
            title = stringResource(R.string.web_session_user_agent_dialog_title),
            onClose = onClose,
            compact = true,
            footer =
                if (canReset) {
                    {
                        OutlinedButton(
                            onClick = onResetDefault,
                            shape = KiyoriUiShapes.control,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.web_session_user_agent_default),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else {
                    null
                },
        ) {
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                containerColor = identityColors.container.copy(alpha = 0.56f),
                borderColor = identityColors.icon.copy(alpha = 0.24f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WebSessionBrowserMenuIconBadge(
                        imageVector = KiyoriActionIcons.userAgent,
                        tone = WebSessionBrowserMenuTone.USER_AGENT,
                        contentDescription = null,
                        containerSize = 38.dp,
                        iconSize = 20.dp,
                        shape = KiyoriUiShapes.control,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = selectedChoice.displayName(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            KiyoriStatusChip(
                                text = if (activeSiteRule != null) activeSiteRule.domain else stringResource(R.string.web_session_user_agent_dialog_title),
                                tone = KiyoriSemanticTone.CYAN,
                                showDot = true,
                            )
                        }
                        if (currentHost.isNotBlank()) {
                            Text(
                                text = currentHost,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = siteUnavailableVisible,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                KiyoriInlineNotice(
                    title = stringResource(R.string.web_session_user_agent_site_unavailable),
                    icon = Icons.Filled.Warning,
                    tone = KiyoriSemanticTone.RED,
                )
            }

            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                cornerRadius = 16.dp,
            ) {
                presetChoices.forEachIndexed { index, choice ->
                    UserAgentChoiceRow(
                        choice = choice,
                        subtitle = choice.presetSubtitle(),
                        selected = choice == selectedChoice,
                        showChevron = false,
                        onClick = { onSelect(choice) },
                    )
                    if (index != presetChoices.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = mist.rowDivider,
                        )
                    }
                }
            }

            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
            ) {
                customChoices.forEachIndexed { index, choice ->
                    val subtitle =
                        when (choice) {
                            UserAgentChoice.CUSTOM_GLOBAL ->
                                customGlobalUserAgent.takeIf { it.isNotBlank() }
                                    ?: stringResource(R.string.web_session_user_agent_input_hint)
                            UserAgentChoice.CUSTOM_SITE ->
                                activeSiteRule?.let { "${it.domain} · ${it.userAgent.ifBlank { stringResource(R.string.web_session_user_agent_default) }}" }
                                    ?: currentHost.takeIf { it.isNotBlank() }
                                    ?: stringResource(R.string.web_session_user_agent_site_unavailable)
                            else -> null
                        }
                    UserAgentChoiceRow(
                        choice = choice,
                        subtitle = subtitle,
                        selected = choice == selectedChoice,
                        showChevron = true,
                        onClick = { onSelect(choice) },
                    )
                    if (index != customChoices.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = mist.rowDivider,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserAgentChoiceRow(
    choice: UserAgentChoice,
    subtitle: String?,
    selected: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    val identityColors = WebSessionBrowserMenuTone.USER_AGENT.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    val rowBg = if (selected) identityColors.container.copy(alpha = 0.55f) else androidx.compose.ui.graphics.Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .kiyoriPressScale(interaction)
            .heightIn(min = 56.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (selected) identityColors.icon.copy(alpha = 0.16f)
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = choice.icon(),
                contentDescription = null,
                tint = if (selected) identityColors.icon else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = choice.displayName(),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) identityColors.content else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(identityColors.icon.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = identityColors.icon,
                )
            }
        } else if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CustomGlobalUserAgentSheet(
    value: String,
    onValueChange: (String) -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit,
    onConfirm: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val presets =
        listOf(
            stringResource(R.string.web_session_user_agent_android) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.ANDROID, ""),
            stringResource(R.string.web_session_user_agent_pc_desktop) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.PC_DESKTOP, ""),
            stringResource(R.string.web_session_user_agent_iphone) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.IPHONE, ""),
            stringResource(R.string.web_session_user_agent_symbian_wap) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.SYMBIAN_WAP, ""),
        )

    Column(modifier = Modifier.fillMaxSize()) {
        KiyoriDrawerScaffold(
            title = stringResource(R.string.web_session_user_agent_custom_global_title),
            onClose = onClose,
            compact = true,
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    KiyoriPrimaryButton(
                        text = stringResource(android.R.string.ok),
                        onClick = onConfirm,
                        enabled = value.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    )
                }
            },
        ) {
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 10.dp),
                ) {
                    WebSessionBrowserMenuIconBadge(
                        imageVector = KiyoriActionIcons.userAgent,
                        tone = WebSessionBrowserMenuTone.USER_AGENT,
                        contentDescription = null,
                        containerSize = 34.dp,
                        iconSize = 18.dp,
                        shape = KiyoriUiShapes.control,
                    )
                    Text(
                        text = stringResource(R.string.web_session_user_agent_input_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KiyoriOutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = { Text(stringResource(R.string.web_session_user_agent_input_hint)) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { (title, preset) ->
                    KiyoriCapsuleChip(
                        label = title,
                        selected = value.trim() == preset && preset.isNotBlank(),
                        compact = true,
                        onClick = { onValueChange(preset) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomSiteUserAgentSheet(
    currentHost: String,
    domain: String,
    userAgent: String,
    onDomainChange: (String) -> Unit,
    onUserAgentChange: (String) -> Unit,
    onUseCurrentHost: () -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit,
    onConfirm: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val domainIsValid = remember(domain) { normalizeWebSessionUserAgentDomain(domain) != null }
    val presets =
        listOf(
            stringResource(R.string.web_session_user_agent_default) to "",
            stringResource(R.string.web_session_user_agent_android) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.ANDROID, ""),
            stringResource(R.string.web_session_user_agent_pc_desktop) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.PC_DESKTOP, ""),
            stringResource(R.string.web_session_user_agent_iphone) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.IPHONE, ""),
            stringResource(R.string.web_session_user_agent_symbian_wap) to
                resolveWebSessionPresetUserAgent(WebSessionUserAgentMode.SYMBIAN_WAP, ""),
        )

    Column(modifier = Modifier.fillMaxSize()) {
        KiyoriDrawerScaffold(
            title = stringResource(R.string.web_session_user_agent_custom_site_title),
            onClose = onClose,
            compact = true,
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onUseCurrentHost,
                        enabled = currentHost.isNotBlank(),
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.web_session_user_agent_full_domain),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                        modifier = Modifier.weight(0.85f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(stringResource(android.R.string.cancel), maxLines = 1)
                    }
                    KiyoriPrimaryButton(
                        text = stringResource(android.R.string.ok),
                        onClick = onConfirm,
                        enabled = domainIsValid,
                        modifier = Modifier.weight(1f),
                    )
                }
            },
        ) {
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 10.dp),
                ) {
                    WebSessionBrowserMenuIconBadge(
                        imageVector = KiyoriActionIcons.userAgent,
                        tone = WebSessionBrowserMenuTone.USER_AGENT,
                        contentDescription = null,
                        containerSize = 34.dp,
                        iconSize = 18.dp,
                        shape = KiyoriUiShapes.control,
                    )
                    Text(
                        text = stringResource(R.string.web_session_user_agent_custom_site_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KiyoriOutlinedTextField(
                        value = domain,
                        onValueChange = onDomainChange,
                        label = { Text(stringResource(R.string.web_session_user_agent_domain)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        isError = domain.isNotBlank() && !domainIsValid,
                    )
                    KiyoriOutlinedTextField(
                        value = userAgent,
                        onValueChange = onUserAgentChange,
                        label = { Text(stringResource(R.string.web_session_user_agent_rule_hint)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { (title, preset) ->
                    KiyoriCapsuleChip(
                        label = title,
                        selected = userAgent.trim() == preset,
                        compact = true,
                        onClick = { onUserAgentChange(preset) },
                    )
                }
            }
        }
    }
}

private fun WebSessionUserAgentMode.toUserAgentChoice(): UserAgentChoice =
    when (this) {
        WebSessionUserAgentMode.ANDROID -> UserAgentChoice.ANDROID
        WebSessionUserAgentMode.PC_DESKTOP -> UserAgentChoice.PC_DESKTOP
        WebSessionUserAgentMode.IPHONE -> UserAgentChoice.IPHONE
        WebSessionUserAgentMode.SYMBIAN_WAP -> UserAgentChoice.SYMBIAN_WAP
        WebSessionUserAgentMode.CUSTOM_GLOBAL -> UserAgentChoice.CUSTOM_GLOBAL
    }

private fun UserAgentChoice.icon(): ImageVector =
    when (this) {
        UserAgentChoice.ANDROID -> Icons.Filled.PhoneAndroid
        UserAgentChoice.PC_DESKTOP -> Icons.Filled.Computer
        UserAgentChoice.IPHONE -> Icons.Filled.PhoneIphone
        UserAgentChoice.SYMBIAN_WAP -> Icons.Filled.DevicesOther
        UserAgentChoice.CUSTOM_GLOBAL -> Icons.Filled.Tune
        UserAgentChoice.CUSTOM_SITE -> Icons.Filled.Language
    }

private fun UserAgentChoice.presetSubtitle(): String? =
    when (this) {
        UserAgentChoice.ANDROID -> "Android Mobile · Chrome"
        UserAgentChoice.PC_DESKTOP -> "Desktop · Chrome"
        UserAgentChoice.IPHONE -> "iOS · Safari"
        UserAgentChoice.SYMBIAN_WAP -> "WAP · 经典精简网页"
        UserAgentChoice.CUSTOM_GLOBAL,
        UserAgentChoice.CUSTOM_SITE -> null
    }

@Composable
private fun UserAgentChoice.displayName(): String =
    when (this) {
        UserAgentChoice.ANDROID -> stringResource(R.string.web_session_user_agent_android)
        UserAgentChoice.PC_DESKTOP -> stringResource(R.string.web_session_user_agent_pc_desktop)
        UserAgentChoice.IPHONE -> stringResource(R.string.web_session_user_agent_iphone)
        UserAgentChoice.SYMBIAN_WAP -> stringResource(R.string.web_session_user_agent_symbian_wap)
        UserAgentChoice.CUSTOM_GLOBAL -> stringResource(R.string.web_session_user_agent_custom_global)
        UserAgentChoice.CUSTOM_SITE -> stringResource(R.string.web_session_user_agent_custom_site)
    }
