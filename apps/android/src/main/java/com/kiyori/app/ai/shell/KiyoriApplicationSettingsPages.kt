package com.kiyori.app.ai.shell

import androidx.annotation.StringRes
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
import com.kiyori.integration.ai.KiyoriBangumiAccountSection
import com.kiyori.integration.ai.KiyoriGitHubAccountSection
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
    val title: String,
    val description: String,
    val icon: ImageVector,
    val iconTone: KiyoriSemanticTone,
    val action: T,
)

internal data class KiyoriNavigationSettingsGroupSpec<T>(
    val title: String,
    val description: String,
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
            title = "外观与语言",
            description = "语言、浅深主题、气泡样式与字体",
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        title = "语言",
                        description = "切换应用界面使用的显示语言",
                        icon = Icons.Default.Language,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriAppearanceSettingsAction.OPEN_LANGUAGE,
                    ),
                    KiyoriNavigationSettingsEntrySpec(
                        title = "主题与外观",
                        description = "浅深主题、字体字号、气泡样式与背景媒体",
                        icon = Icons.Default.Palette,
                        iconTone = KiyoriSemanticTone.PINK,
                        action = KiyoriAppearanceSettingsAction.OPEN_THEME,
                    ),
                ),
        ),
        KiyoriNavigationSettingsGroupSpec(
            title = "显示与排版",
            description = "显示行为、边距与正文排版",
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        title = "全局显示",
                        description = "工具折叠、通知提示与运行行为",
                        icon = Icons.Default.Visibility,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriAppearanceSettingsAction.OPEN_GLOBAL_DISPLAY,
                    ),
                    KiyoriNavigationSettingsEntrySpec(
                        title = "布局调整",
                        description = "调整对话边距、行高、字距与段落间距",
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

internal const val KIYORI_ACCOUNT_SETTINGS_PAGE_TITLE = "我的账号"
internal const val KIYORI_DATA_SETTINGS_PAGE_TITLE = "数据备份"

internal val kiyoriDataSettingsGroups =
    listOf(
        KiyoriNavigationSettingsGroupSpec(
            title = "备份与恢复",
            description = "聊天记录、角色卡、记忆库、模型配置与整机快照",
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        title = "数据备份与恢复",
                        description = "按模块导出导入、数据库自动备份与完整数据快照",
                        icon = Icons.Default.Backup,
                        iconTone = KiyoriSemanticTone.GREEN,
                        action = KiyoriDataSettingsAction.OPEN_BACKUP,
                    ),
                ),
        ),
        KiyoriNavigationSettingsGroupSpec(
            title = "对话与工作区整理",
            description = "角色统计、批量分组与残留工作区清理",
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        title = "聊天历史管理",
                        description = "统计、批量归类角色与分组、重建记忆与清理工作区",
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
        when {
            useSystemTheme -> "跟随系统"
            themeMode == UserPreferencesManager.THEME_MODE_DARK -> "深色"
            else -> "浅色"
        }
    val styleSummary =
        if (chatStyle == UserPreferencesManager.CHAT_STYLE_BUBBLE) "气泡" else "经典"

    KiyoriNavigationSettingsPage(
        title = "界面定制",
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
    val chatSummary = if (chatHistories.isNotEmpty()) "${chatHistories.size} 条对话" else null

    KiyoriNavigationSettingsPage(
        title = KIYORI_DATA_SETTINGS_PAGE_TITLE,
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
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    KiyoriCollapsingSettingsPage(
        title = KIYORI_ACCOUNT_SETTINGS_PAGE_TITLE,
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "kiyori_account") {
            KiyoriAccountSection()
        }
        item(key = "connected_services_header") {
            KiyoriConnectedServicesSectionHeader()
        }
        item(key = "github_account") {
            KiyoriGitHubAccountSection()
        }
        item(key = "bilibili_account") {
            KiyoriBilibiliAccountSection()
        }
        item(key = "doubao_account") {
            KiyoriDoubaoAccountSection()
        }
        item(key = "bangumi_account") {
            KiyoriBangumiAccountSection()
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
        items(groups, key = KiyoriNavigationSettingsGroupSpec<T>::title) { group ->
            KiyoriSettingsGroupSection(
                title = group.title,
                description = group.description,
            ) {
                group.entries.forEachIndexed { index, entry ->
                    KiyoriSettingsRow(
                        title = entry.title,
                        description = entry.description,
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
