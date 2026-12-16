package com.kiyori.app.ai.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.preferences.WaifuPreferences
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.integration.ai.KiyoriBangumiAccountSummaryCard
import com.kiyori.integration.ai.KiyoriGitHubAccountSummaryCard
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.launch

internal enum class KiyoriAiAssistantSettingsAction {
    OPEN_MODEL_CONFIG,
    OPEN_FUNCTIONAL_CONFIG,
    OPEN_MODEL_PROMPTS,
    OPEN_USER_PREFERENCES,
    OPEN_AVATAR_SETTINGS,
    OPEN_WAIFU_MODE,
    OPEN_VOICE_WAKEUP_SETTINGS,
    OPEN_CONTEXT_SUMMARY,
    OPEN_TOOL_PERMISSIONS,
    OPEN_TOKEN_USAGE,
    OPEN_EXTERNAL_HTTP_CHAT,
    OPEN_ARTIFACT_STORAGE,
}

internal data class KiyoriAiAssistantSettingsEntrySpec(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val icon: ImageVector,
    val iconTone: KiyoriSemanticTone,
    val action: KiyoriAiAssistantSettingsAction,
)

internal data class KiyoriAiAssistantSettingsGroupSpec(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val entries: List<KiyoriAiAssistantSettingsEntrySpec>,
)

internal data class KiyoriNavigationSettingsEntrySpec<T>(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val icon: ImageVector,
    val iconTone: KiyoriSemanticTone,
    val action: T,
)

internal data class KiyoriNavigationSettingsGroupSpec<T>(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val entries: List<KiyoriNavigationSettingsEntrySpec<T>>,
)

internal val kiyoriAiAssistantSettingsGroups =
    listOf(
        KiyoriAiAssistantSettingsGroupSpec(
            titleRes = R.string.kiyori_ai_settings_group_model_generation,
            descriptionRes = R.string.kiyori_ai_settings_group_model_generation_desc,
            entries =
                listOf(
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_model_api,
                        descriptionRes = R.string.kiyori_ai_settings_model_api_desc,
                        icon = Icons.Outlined.Settings,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_function_models,
                        descriptionRes = R.string.kiyori_ai_settings_function_models_desc,
                        icon = Icons.Outlined.Tune,
                        iconTone = KiyoriSemanticTone.CYAN,
                        action = KiyoriAiAssistantSettingsAction.OPEN_FUNCTIONAL_CONFIG,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_prompts_roles,
                        descriptionRes = R.string.kiyori_ai_settings_prompts_roles_desc,
                        icon = Icons.AutoMirrored.Filled.Chat,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriAiAssistantSettingsAction.OPEN_MODEL_PROMPTS,
                    ),
                ),
        ),
        KiyoriAiAssistantSettingsGroupSpec(
            titleRes = R.string.kiyori_ai_settings_group_personalization,
            descriptionRes = R.string.kiyori_ai_settings_group_personalization_desc,
            entries =
                listOf(
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_user_profile,
                        descriptionRes = R.string.kiyori_ai_settings_user_profile_desc,
                        icon = Icons.Default.Person,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriAiAssistantSettingsAction.OPEN_USER_PREFERENCES,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_avatar,
                        descriptionRes = R.string.kiyori_ai_settings_avatar_desc,
                        icon = Icons.Default.Face,
                        iconTone = KiyoriSemanticTone.PINK,
                        action = KiyoriAiAssistantSettingsAction.OPEN_AVATAR_SETTINGS,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_reply_expression,
                        descriptionRes = R.string.kiyori_ai_settings_reply_expression_desc,
                        icon = Icons.Default.Forum,
                        iconTone = KiyoriSemanticTone.CYAN,
                        action = KiyoriAiAssistantSettingsAction.OPEN_WAIFU_MODE,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_voice_wakeup,
                        descriptionRes = R.string.kiyori_ai_settings_voice_wakeup_desc,
                        icon = Icons.Default.Mic,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriAiAssistantSettingsAction.OPEN_VOICE_WAKEUP_SETTINGS,
                    ),
                ),
        ),
        KiyoriAiAssistantSettingsGroupSpec(
            titleRes = R.string.kiyori_ai_settings_group_context_tools,
            descriptionRes = R.string.kiyori_ai_settings_group_context_tools_desc,
            entries =
                listOf(
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_context_summary,
                        descriptionRes = R.string.kiyori_ai_settings_context_summary_desc,
                        icon = Icons.Default.History,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        action = KiyoriAiAssistantSettingsAction.OPEN_CONTEXT_SUMMARY,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_tool_permissions,
                        descriptionRes = R.string.kiyori_ai_settings_tool_permissions_desc,
                        icon = Icons.Default.Security,
                        iconTone = KiyoriSemanticTone.RED,
                        action = KiyoriAiAssistantSettingsAction.OPEN_TOOL_PERMISSIONS,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_artifact_storage,
                        descriptionRes = R.string.kiyori_ai_settings_artifact_storage_desc,
                        icon = Icons.Default.Dashboard,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriAiAssistantSettingsAction.OPEN_ARTIFACT_STORAGE,
                    ),
                ),
        ),
        KiyoriAiAssistantSettingsGroupSpec(
            titleRes = R.string.kiyori_ai_settings_group_service_usage,
            descriptionRes = R.string.kiyori_ai_settings_group_service_usage_desc,
            entries =
                listOf(
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_usage_cost,
                        descriptionRes = R.string.kiyori_ai_settings_usage_cost_desc,
                        icon = Icons.Default.BarChart,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriAiAssistantSettingsAction.OPEN_TOKEN_USAGE,
                    ),
                    KiyoriAiAssistantSettingsEntrySpec(
                        titleRes = R.string.kiyori_ai_settings_lan_automation,
                        descriptionRes = R.string.kiyori_ai_settings_lan_automation_desc,
                        icon = Icons.Default.Cloud,
                        iconTone = KiyoriSemanticTone.CYAN,
                        action = KiyoriAiAssistantSettingsAction.OPEN_EXTERNAL_HTTP_CHAT,
                    ),
                ),
        ),
    )

internal enum class KiyoriAppearanceSettingsAction {
    OPEN_LANGUAGE,
    OPEN_THEME,
    OPEN_GLOBAL_DISPLAY,
    OPEN_LAYOUT_ADJUSTMENT,
}

internal val kiyoriAppearanceSettingsGroups =
    listOf(
        KiyoriNavigationSettingsGroupSpec(
            titleRes = R.string.kiyori_appearance_settings_group_appearance_title,
            descriptionRes = R.string.kiyori_appearance_settings_group_appearance_desc,
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.kiyori_appearance_settings_language_title,
                        descriptionRes = R.string.kiyori_appearance_settings_language_desc,
                        icon = Icons.Default.Language,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriAppearanceSettingsAction.OPEN_LANGUAGE,
                    ),
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.kiyori_appearance_settings_theme_title,
                        descriptionRes = R.string.kiyori_appearance_settings_theme_desc,
                        icon = Icons.Default.Palette,
                        iconTone = KiyoriSemanticTone.PINK,
                        action = KiyoriAppearanceSettingsAction.OPEN_THEME,
                    ),
                ),
        ),
        KiyoriNavigationSettingsGroupSpec(
            titleRes = R.string.kiyori_appearance_settings_group_display_title,
            descriptionRes = R.string.kiyori_appearance_settings_group_display_desc,
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.kiyori_appearance_settings_global_display_title,
                        descriptionRes = R.string.kiyori_appearance_settings_global_display_desc,
                        icon = Icons.Default.Visibility,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriAppearanceSettingsAction.OPEN_GLOBAL_DISPLAY,
                    ),
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.kiyori_appearance_settings_layout_title,
                        descriptionRes = R.string.kiyori_appearance_settings_layout_desc,
                        icon = Icons.Default.Dashboard,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        action = KiyoriAppearanceSettingsAction.OPEN_LAYOUT_ADJUSTMENT,
                    ),
                ),
        ),
    )

internal enum class KiyoriDataSettingsAction {
    OPEN_BACKUP,
    OPEN_CHAT_HISTORY,
}

internal val KIYORI_ACCOUNT_SETTINGS_PAGE_TITLE_RES = R.string.kiyori_account_settings_title
internal val KIYORI_DATA_SETTINGS_PAGE_TITLE_RES = R.string.kiyori_data_settings_title

internal enum class KiyoriAccountCenterAction {
    OPEN_KIYORI,
    OPEN_GITHUB,
    OPEN_BILIBILI,
    OPEN_DOUBAO,
    OPEN_BANGUMI,
}

internal val kiyoriDataSettingsGroups =
    listOf(
        KiyoriNavigationSettingsGroupSpec(
            titleRes = R.string.kiyori_data_settings_group_backup_title,
            descriptionRes = R.string.kiyori_data_settings_group_backup_desc,
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.kiyori_data_settings_backup_title,
                        descriptionRes = R.string.kiyori_data_settings_backup_desc,
                        icon = Icons.Default.Backup,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriDataSettingsAction.OPEN_BACKUP,
                    ),
                ),
        ),
        KiyoriNavigationSettingsGroupSpec(
            titleRes = R.string.kiyori_data_settings_chat_group_title,
            descriptionRes = R.string.kiyori_data_settings_chat_group_desc,
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.kiyori_data_settings_chat_history_title,
                        descriptionRes = R.string.kiyori_data_settings_chat_history_desc,
                        icon = Icons.Default.History,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriDataSettingsAction.OPEN_CHAT_HISTORY,
                    ),
                ),
        ),
    )

@Composable
internal fun KiyoriAiAssistantSettingsPage(
    onAction: (KiyoriAiAssistantSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val toolPermissionSystem = remember(context) { ToolPermissionSystem.getInstance(context.applicationContext) }
    val waifuPreferences = remember(context) { WaifuPreferences.getInstance(context.applicationContext) }
    val modelIds by modelConfigManager.configListFlow.collectAsState(initial = emptyList())
    val masterPermission by toolPermissionSystem.masterSwitchFlow.collectAsState(initial = PermissionLevel.ASK)
    val externalHttpState by AIForegroundService.externalHttpState.collectAsState()
    val replyExpressionEnabled by waifuPreferences.enableWaifuModeFlow.collectAsState(initial = false)

    val modelCountValue =
        if (modelIds.isNotEmpty()) {
            stringResource(R.string.kiyori_ai_settings_value_configs, modelIds.size)
        } else {
            null
        }
    val permissionValue =
        when (masterPermission) {
            PermissionLevel.ALLOW -> stringResource(R.string.permission_level_allow)
            PermissionLevel.ASK -> stringResource(R.string.permission_level_ask)
            PermissionLevel.FORBID -> stringResource(R.string.permission_level_forbid)
        }
    val httpServiceValue =
        if (externalHttpState.isRunning && externalHttpState.port != null) {
            ":${externalHttpState.port}"
        } else {
            null
        }
    val replyExpressionValue =
        if (replyExpressionEnabled) {
            stringResource(R.string.kiyori_ai_settings_value_enabled)
        } else {
            null
        }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_ai_settings_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        items(
            items = kiyoriAiAssistantSettingsGroups,
            key = KiyoriAiAssistantSettingsGroupSpec::titleRes,
        ) { group ->
            KiyoriSettingsGroupSection(
                title = stringResource(group.titleRes),
                description = stringResource(group.descriptionRes),
            ) {
                group.entries.forEachIndexed { index, entry ->
                    val liveValue =
                        when (entry.action) {
                            KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG -> modelCountValue
                            KiyoriAiAssistantSettingsAction.OPEN_TOOL_PERMISSIONS -> permissionValue
                            KiyoriAiAssistantSettingsAction.OPEN_EXTERNAL_HTTP_CHAT -> httpServiceValue
                            KiyoriAiAssistantSettingsAction.OPEN_WAIFU_MODE -> replyExpressionValue
                            else -> null
                        }
                    KiyoriSettingsRow(
                        title = stringResource(entry.titleRes),
                        description = stringResource(entry.descriptionRes),
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = entry.icon,
                        iconTone = entry.iconTone,
                        value = liveValue,
                        onClick = { onAction(entry.action) },
                    )
                    if (index != group.entries.lastIndex) {
                        KiyoriSettingsDivider()
                    }
                }
            }
        }
    }
}

@Composable
internal fun KiyoriAppearanceSettingsPage(
    onAction: (KiyoriAppearanceSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferencesManager =
        remember(context) { UserPreferencesManager.getInstance(context.applicationContext) }
    val useSystemTheme by preferencesManager.useSystemTheme.collectAsState(initial = false)
    val themeMode by
        preferencesManager.themeMode.collectAsState(initial = UserPreferencesManager.THEME_MODE_LIGHT)
    val chatStyle by
        preferencesManager.chatStyle.collectAsState(initial = UserPreferencesManager.CHAT_STYLE_CURSOR)
    val currentLanguageCode = remember(context) { LocaleUtils.getCurrentLanguage(context) }
    val currentLanguageLabel =
        remember(currentLanguageCode) {
            LocaleUtils.getSupportedLanguages()
                .firstOrNull { it.code == currentLanguageCode }
                ?.displayName
        }
    val themeSummary =
        stringResource(
            when {
                useSystemTheme -> R.string.kiyori_appearance_summary_follow_system
                themeMode == UserPreferencesManager.THEME_MODE_DARK ->
                    R.string.kiyori_appearance_summary_dark
                else -> R.string.kiyori_appearance_summary_light
            },
        )
    val styleSummary =
        stringResource(
            if (chatStyle == UserPreferencesManager.CHAT_STYLE_BUBBLE) {
                R.string.kiyori_appearance_summary_bubble
            } else {
                R.string.kiyori_appearance_summary_classic
            },
        )

    KiyoriNavigationSettingsPage(
        title = stringResource(R.string.kiyori_appearance_settings_title),
        groups = kiyoriAppearanceSettingsGroups,
        onAction = onAction,
        valueProvider = { action ->
            when (action) {
                KiyoriAppearanceSettingsAction.OPEN_LANGUAGE -> currentLanguageLabel
                KiyoriAppearanceSettingsAction.OPEN_THEME -> "$themeSummary · $styleSummary"
                KiyoriAppearanceSettingsAction.OPEN_GLOBAL_DISPLAY -> null
                KiyoriAppearanceSettingsAction.OPEN_LAYOUT_ADJUSTMENT -> null
            }
        },
        modifier = modifier,
    )
}

@Composable
internal fun KiyoriDataSettingsPage(
    onAction: (KiyoriDataSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val chatHistoryManager =
        remember(context) { ChatHistoryManager.getInstance(context.applicationContext) }
    val chatHistories by chatHistoryManager.chatHistoriesFlow.collectAsState(initial = emptyList())
    val visibleChatCount = chatHistories.count { !it.isSubagent }
    val chatSummary =
        if (visibleChatCount > 0) {
            stringResource(R.string.kiyori_data_settings_chat_count, visibleChatCount)
        } else {
            null
        }

    KiyoriNavigationSettingsPage(
        title = stringResource(KIYORI_DATA_SETTINGS_PAGE_TITLE_RES),
        groups = kiyoriDataSettingsGroups,
        onAction = onAction,
        valueProvider = { action ->
            when (action) {
                KiyoriDataSettingsAction.OPEN_BACKUP -> null
                KiyoriDataSettingsAction.OPEN_CHAT_HISTORY -> chatSummary
            }
        },
        modifier = modifier,
    )
}

@Composable
internal fun KiyoriAccountConnectionsSettingsPage(
    onAction: (KiyoriAccountCenterAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val owner = remember(context) { KiyoriAccountRepository.getInstance(context.applicationContext) }
    val view by owner.view.collectAsStateWithLifecycle()
    var accountInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(owner) {
        try {
            owner.initialize()
        } finally {
            accountInitialized = true
        }
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(KIYORI_ACCOUNT_SETTINGS_PAGE_TITLE_RES),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "kiyori_account_summary") {
            KiyoriAccountCompactIdentityCard(
                view = view,
                onClick = { onAction(KiyoriAccountCenterAction.OPEN_KIYORI) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                loading = !accountInitialized,
            )
        }
        item(key = "connected_services_header") {
            KiyoriConnectedServicesSectionHeader()
        }
        item(key = "github_account") {
            KiyoriGitHubAccountSummaryCard(
                onClick = { onAction(KiyoriAccountCenterAction.OPEN_GITHUB) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        item(key = "bilibili_account") {
            KiyoriBilibiliAccountSummaryCard(
                onClick = { onAction(KiyoriAccountCenterAction.OPEN_BILIBILI) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        item(key = "doubao_account") {
            KiyoriDoubaoAccountSummaryCard(
                onClick = { onAction(KiyoriAccountCenterAction.OPEN_DOUBAO) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        item(key = "bangumi_account") {
            KiyoriBangumiAccountSummaryCard(
                onClick = { onAction(KiyoriAccountCenterAction.OPEN_BANGUMI) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun <T> KiyoriNavigationSettingsPage(
    title: String,
    groups: List<KiyoriNavigationSettingsGroupSpec<T>>,
    onAction: (T) -> Unit,
    valueProvider: (T) -> String? = { null },
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    KiyoriCollapsingSettingsPage(
        title = title,
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        items(groups, key = KiyoriNavigationSettingsGroupSpec<T>::titleRes) { group ->
            KiyoriSettingsGroupSection(
                title = stringResource(group.titleRes),
                description = stringResource(group.descriptionRes),
            ) {
                group.entries.forEachIndexed { index, entry ->
                    KiyoriSettingsRow(
                        title = stringResource(entry.titleRes),
                        description = stringResource(entry.descriptionRes),
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = entry.icon,
                        iconTone = entry.iconTone,
                        value = valueProvider(entry.action),
                        onClick = { onAction(entry.action) },
                    )
                    if (index != group.entries.lastIndex) {
                        KiyoriSettingsDivider()
                    }
                }
            }
        }
    }
}
