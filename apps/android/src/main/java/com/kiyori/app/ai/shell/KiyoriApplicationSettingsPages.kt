package com.kiyori.app.ai.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.getModelList
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.data.backup.BackupDirectoryStats
import com.kiyori.data.backup.scanBackupDirectoryStats
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.ChatLayoutProfile
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.preferences.WaifuPreferences
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.feature.settings.components.AssistantNoMatches
import com.kiyori.feature.settings.components.AssistantSearch
import com.kiyori.feature.settings.components.AssistantStatusPill
import com.kiyori.integration.ai.KiyoriBangumiAccountSummaryCard
import com.kiyori.integration.ai.KiyoriGitHubAccountSummaryCard
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriAiAssistantSettingsPage(
    onAction: (KiyoriAiAssistantSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val colors = LocalKiyoriSettingsColors.current
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val functionalConfigManager = remember(context) { FunctionalConfigManager(context.applicationContext) }
    val toolPermissionSystem = remember(context) { ToolPermissionSystem.getInstance(context.applicationContext) }
    val waifuPreferences = remember(context) { WaifuPreferences.getInstance(context.applicationContext) }
    val wakePrefs = remember(context) { WakeWordPreferences(context.applicationContext) }
    val activePromptManager = remember(context) { ActivePromptManager.getInstance(context.applicationContext) }
    val characterCardManager = remember(context) { CharacterCardManager.getInstance(context.applicationContext) }
    val characterGroupCardManager = remember(context) { CharacterGroupCardManager.getInstance(context.applicationContext) }
    val modelIds by modelConfigManager.configListFlow.collectAsState(initial = emptyList())
    val masterPermission by toolPermissionSystem.masterSwitchFlow.collectAsStateWithLifecycle<PermissionLevel?>(initialValue = null)
    val externalHttpState by AIForegroundService.externalHttpState.collectAsState()
    val replyExpressionEnabled by waifuPreferences.enableWaifuModeFlow.collectAsState(initial = false)
    val wakePhrase by wakePrefs.wakePhraseFlow.collectAsState(initial = WakeWordPreferences.DEFAULT_WAKE_PHRASE)
    val wakeListening by wakePrefs.alwaysListeningEnabledFlow.collectAsState(initial = false)
    val activePrompt by activePromptManager.activePromptFlow.collectAsState(
        initial = ActivePrompt.CharacterCard(CharacterCardManager.DEFAULT_CHARACTER_CARD_ID),
    )
    val activeCharacterName by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCardFlow(prompt.id)
            is ActivePrompt.CharacterGroup -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activeGroupName by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterGroup -> characterGroupCardManager.getCharacterGroupCardFlow(prompt.id)
            is ActivePrompt.CharacterCard -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activePromptLabel = (activeGroupName?.name ?: activeCharacterName?.name)?.takeIf(String::isNotBlank)
    val assignments by functionalConfigManager.functionConfigMappingWithIndexFlow
        .collectAsStateWithLifecycle<Map<FunctionType, FunctionConfigMapping>?>(initialValue = null)
    val chat = assignments?.get(FunctionType.CHAT) ?: FunctionConfigMapping()
    var retryToken by remember { mutableIntStateOf(0) }
    var loading by remember(chat.configId, retryToken) { mutableStateOf(true) }
    var failed by remember(chat.configId, retryToken) { mutableStateOf(false) }
    var activeChatConfigName by remember(chat.configId) { mutableStateOf<String?>(null) }
    var activeChatModelLabel by remember(chat.configId, chat.modelIndex) { mutableStateOf<String?>(null) }
    LaunchedEffect(chat, assignments != null, retryToken) {
        if (assignments == null) return@LaunchedEffect
        failed = false
        try {
            modelConfigManager.getModelConfigLoadStateFlow(chat.configId).collect { state ->
                val config = (state as? ModelConfigManager.ModelConfigLoadState.Ready)?.config
                activeChatConfigName = config?.name?.takeIf(String::isNotBlank)
                activeChatModelLabel = config?.let {
                    getModelList(it.modelName).getOrNull(chat.modelIndex)?.takeIf(String::isNotBlank)
                        ?: getModelList(it.modelName).firstOrNull()?.takeIf(String::isNotBlank)
                }
                failed = state is ModelConfigManager.ModelConfigLoadState.Corrupted
                loading = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed = true
            loading = false
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val catalog = remember(resources, configuration) { assistantSettingsCatalog { resources.getString(it) } }
    val matches = remember(query, catalog) { assistantSearchResults(catalog, query) }

    val modelCountValue =
        if (modelIds.isNotEmpty()) {
            stringResource(R.string.kiyori_ai_settings_value_configs, modelIds.size)
        } else {
            null
        }
    val permissionValue =
        when (masterPermission) {
            null -> null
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
    val voiceWakeSummary =
        when {
            wakeListening && wakePhrase.isNotBlank() -> stringResource(R.string.kiyori_ai_settings_listening, wakePhrase)
            wakePhrase.isNotBlank() -> "「$wakePhrase」"
            else -> null
        }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_ai_settings_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "assistant_search") {
            AssistantSearch(
                query = query,
                placeholder = stringResource(R.string.assistant_ws_search),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) { query = it }
        }

        if (query.isBlank()) {
            item(key = "chat_assignment") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.card,
                    color = colors.cardBackground,
                    border = BorderStroke(0.6.dp, colors.divider),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.AutoAwesome,
                                tone = if (failed) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE,
                                contentDescription = null,
                                containerSize = 44.dp,
                                iconSize = 22.dp,
                                toneIsAuthoritative = true,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.assistant_ws_chat_model),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.secondaryText,
                                )
                                Text(
                                    text = when {
                                        loading -> stringResource(R.string.loading)
                                        failed -> stringResource(R.string.assistant_ws_unavailable)
                                        else -> activeChatModelLabel ?: stringResource(R.string.kiyori_ai_settings_no_chat_model)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (failed) MaterialTheme.colorScheme.error else colors.primaryText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                activeChatConfigName?.takeIf { !loading && !failed }?.let { configName ->
                                    Text(
                                        text = configName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (failed) {
                                TextButton(onClick = { retryToken++ }) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.toolbox_retry))
                                }
                            } else if (!loading) {
                                AssistantStatusPill(
                                    text = if (activeChatModelLabel != null) {
                                        stringResource(R.string.assistant_ws_ready)
                                    } else {
                                        stringResource(R.string.kiyori_ai_settings_no_chat_model)
                                    },
                                    tone = if (activeChatModelLabel != null) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                                    showDot = activeChatModelLabel != null,
                                )
                            }
                        }
                        if (modelCountValue != null || httpServiceValue != null || activePromptLabel != null) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                modelCountValue?.let {
                                    AssistantStatusPill(text = it, tone = KiyoriSemanticTone.BLUE)
                                }
                                activePromptLabel?.let {
                                    AssistantStatusPill(text = it, tone = KiyoriSemanticTone.PURPLE)
                                }
                                httpServiceValue?.let {
                                    AssistantStatusPill(text = "HTTP $it", tone = KiyoriSemanticTone.GREEN, showDot = true)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onAction(KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG) },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.assistant_ws_configure),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            FilledTonalButton(
                                onClick = { onAction(KiyoriAiAssistantSettingsAction.OPEN_FUNCTIONAL_CONFIG) },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.assistant_ws_assign),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (query.isNotBlank() && matches.isEmpty()) {
            item(key = "no_settings") {
                AssistantNoMatches(
                    onReset = { query = "" },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        } else {
            val groups = if (query.isBlank()) kiyoriAiAssistantSettingsGroups else listOf(
                KiyoriAiAssistantSettingsGroupSpec(
                    titleRes = R.string.assistant_ws_results,
                    descriptionRes = R.string.assistant_ws_customize,
                    entries = matches,
                )
            )
            items(items = groups, key = KiyoriAiAssistantSettingsGroupSpec::titleRes) { group ->
                KiyoriSettingsGroupSection(
                    title = if (query.isBlank()) stringResource(group.titleRes)
                        else stringResource(group.titleRes, matches.size),
                    description = stringResource(group.descriptionRes),
                ) {
                    group.entries.forEachIndexed { index, entry ->
                        val liveValue = when (entry.action) {
                            KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG -> modelCountValue
                            KiyoriAiAssistantSettingsAction.OPEN_MODEL_PROMPTS -> activePromptLabel
                            KiyoriAiAssistantSettingsAction.OPEN_TOOL_PERMISSIONS -> permissionValue
                            KiyoriAiAssistantSettingsAction.OPEN_EXTERNAL_HTTP_CHAT -> httpServiceValue
                            KiyoriAiAssistantSettingsAction.OPEN_WAIFU_MODE -> replyExpressionValue
                            KiyoriAiAssistantSettingsAction.OPEN_VOICE_WAKEUP_SETTINGS -> voiceWakeSummary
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
                        if (index != group.entries.lastIndex) KiyoriSettingsDivider()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriAppearanceSettingsPage(
    onAction: (KiyoriAppearanceSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val scope = rememberCoroutineScope()
    val preferencesManager =
        remember(context) { UserPreferencesManager.getInstance(context.applicationContext) }
    val displayPreferencesManager =
        remember(context) { DisplayPreferencesManager.getInstance(context.applicationContext) }
    val useSystemTheme by preferencesManager.useSystemTheme.collectAsState(initial = false)
    val themeMode by
        preferencesManager.themeMode.collectAsState(initial = UserPreferencesManager.THEME_MODE_LIGHT)
    val chatStyle by
        preferencesManager.chatStyle.collectAsState(initial = UserPreferencesManager.CHAT_STYLE_CURSOR)
    val layoutProfile by preferencesManager.chatLayoutProfile.collectAsState(initial = ChatLayoutProfile())
    val visualAnswersEnabled by displayPreferencesManager.enableVisualAnswers.collectAsState(initial = true)
    val preferredLanguageCode = remember(context) { LocaleUtils.getPreferredLanguageCode(context) }
    val resolvedLanguageCode = remember(context) { LocaleUtils.getCurrentLanguage(context) }
    val supportedLanguages = remember { LocaleUtils.getSupportedLanguages() }
    val resolvedLanguageName = remember(resolvedLanguageCode, supportedLanguages) {
        supportedLanguages.firstOrNull { it.code == resolvedLanguageCode }?.nativeName ?: resolvedLanguageCode
    }
    val currentLanguageLabel = if (preferredLanguageCode == LocaleUtils.LanguageCodes.AUTO) {
        stringResource(R.string.ki_lang_summary_system, resolvedLanguageName)
    } else {
        supportedLanguages.firstOrNull { it.code == preferredLanguageCode }?.nativeName ?: resolvedLanguageName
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
    val layoutSummary = when (layoutProfile) {
        ChatLayoutProfile.Compact -> stringResource(R.string.ki_layout_compact)
        ChatLayoutProfile.Reading -> stringResource(R.string.ki_layout_reading)
        else -> stringResource(R.string.ki_appearance_layout_badge, layoutProfile.lineHeight)
    }
    val displaySummary = stringResource(
        if (visualAnswersEnabled) R.string.ki_appearance_display_summary_visual
        else R.string.ki_appearance_display_summary_plain,
    )

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_appearance_settings_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "appearance_quick_theme_switcher") {
            val selectedQuick = when {
                useSystemTheme -> 0
                themeMode == UserPreferencesManager.THEME_MODE_DARK -> 2
                else -> 1
            }
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_appearance_quick_theme),
                description = stringResource(
                    R.string.kiyori_appearance_quick_theme_desc,
                    stringResource(R.string.kiyori_appearance_settings_theme_title),
                ),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppearanceThemePreviewOption(
                            label = stringResource(R.string.kiyori_appearance_summary_follow_system),
                            icon = Icons.Outlined.BrightnessAuto,
                            swatchTop = Color(0xFFF3F4F6),
                            swatchBottom = Color(0xFF1C1F26),
                            selected = selectedQuick == 0,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch { preferencesManager.saveThemeSettings(useSystemTheme = true) }
                            },
                        )
                        AppearanceThemePreviewOption(
                            label = stringResource(R.string.kiyori_appearance_summary_light),
                            icon = Icons.Outlined.LightMode,
                            swatchTop = Color(0xFFFFFFFF),
                            swatchBottom = Color(0xFFE9EEF6),
                            selected = selectedQuick == 1,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    preferencesManager.saveThemeSettings(
                                        themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
                                        useSystemTheme = false,
                                    )
                                }
                            },
                        )
                        AppearanceThemePreviewOption(
                            label = stringResource(R.string.kiyori_appearance_summary_dark),
                            icon = Icons.Outlined.DarkMode,
                            swatchTop = Color(0xFF181B22),
                            swatchBottom = Color(0xFF282E3A),
                            selected = selectedQuick == 2,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    preferencesManager.saveThemeSettings(
                                        themeMode = UserPreferencesManager.THEME_MODE_DARK,
                                        useSystemTheme = false,
                                    )
                                }
                            },
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AssistantStatusPill(text = styleSummary, tone = KiyoriSemanticTone.PINK)
                        AssistantStatusPill(text = layoutSummary, tone = KiyoriSemanticTone.ORANGE)
                        AssistantStatusPill(text = currentLanguageLabel, tone = KiyoriSemanticTone.BLUE)
                    }
                }
            }
        }
        items(kiyoriAppearanceSettingsGroups, key = KiyoriNavigationSettingsGroupSpec<KiyoriAppearanceSettingsAction>::titleRes) { group ->
            KiyoriSettingsGroupSection(
                title = stringResource(group.titleRes),
                description = stringResource(group.descriptionRes),
            ) {
                group.entries.forEachIndexed { index, entry ->
                    val value = when (entry.action) {
                        KiyoriAppearanceSettingsAction.OPEN_LANGUAGE -> currentLanguageLabel
                        KiyoriAppearanceSettingsAction.OPEN_THEME -> "$themeSummary · $styleSummary"
                        KiyoriAppearanceSettingsAction.OPEN_GLOBAL_DISPLAY -> displaySummary
                        KiyoriAppearanceSettingsAction.OPEN_LAYOUT_ADJUSTMENT -> layoutSummary
                    }
                    KiyoriSettingsRow(
                        title = stringResource(entry.titleRes),
                        description = stringResource(entry.descriptionRes),
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = entry.icon,
                        iconTone = entry.iconTone,
                        value = value,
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
private fun AppearanceThemePreviewOption(
    label: String,
    icon: ImageVector,
    swatchTop: Color,
    swatchBottom: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier
            .clip(KiyoriUiShapes.control)
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = KiyoriUiShapes.control,
        color = if (selected) colors.accent.copy(alpha = 0.12f) else colors.pageBackground,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 0.7.dp,
            color = if (selected) colors.accent else colors.divider,
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .clip(KiyoriUiShapes.small)
                    .background(swatchTop),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .align(Alignment.BottomCenter)
                        .background(swatchBottom),
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) colors.accent else colors.secondaryText,
                    modifier = Modifier.size(16.dp).align(Alignment.Center),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) colors.accent else colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriDataSettingsPage(
    onAction: (KiyoriDataSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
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
    var backupStats by remember { mutableStateOf<BackupDirectoryStats?>(null) }
    LaunchedEffect(context) {
        backupStats = runCatching { scanBackupDirectoryStats(context.applicationContext) }.getOrNull()
    }
    val totalBackupFiles = backupStats?.totalFileCount ?: 0
    val unreadableDirCount = backupStats?.unreadableDirCount ?: 0
    val latestBackupTimeLabel = remember(backupStats) {
        backupStats?.latestRoomBackupTimeMillis?.let { latest ->
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(latest))
        }
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(KIYORI_DATA_SETTINGS_PAGE_TITLE_RES),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "data_health_hero") {
            val colors = LocalKiyoriSettingsColors.current
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
                border = BorderStroke(0.6.dp, colors.divider),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Outlined.CloudDone,
                            tone = if (unreadableDirCount > 0) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.GREEN,
                            contentDescription = null,
                            containerSize = 44.dp,
                            iconSize = 22.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.kiyori_data_settings_overview),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryText,
                            )
                            val counts = stringResource(
                                R.string.kiyori_data_settings_overview_counts,
                                visibleChatCount,
                                totalBackupFiles,
                            )
                            Text(
                                text = if (latestBackupTimeLabel == null) counts else stringResource(
                                    R.string.kiyori_data_settings_overview_snapshot,
                                    counts,
                                    latestBackupTimeLabel,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AssistantStatusPill(
                            text = stringResource(R.string.ki_data_pill_chats, visibleChatCount),
                            tone = KiyoriSemanticTone.BLUE,
                        )
                        AssistantStatusPill(
                            text = stringResource(R.string.ki_data_pill_backups, totalBackupFiles),
                            tone = KiyoriSemanticTone.GREEN,
                        )
                        if (latestBackupTimeLabel != null) {
                            AssistantStatusPill(
                                text = stringResource(R.string.ki_data_pill_latest, latestBackupTimeLabel),
                                tone = KiyoriSemanticTone.CYAN,
                                showDot = true,
                            )
                        }
                        if (unreadableDirCount > 0) {
                            AssistantStatusPill(
                                text = stringResource(R.string.ki_data_pill_unreadable, unreadableDirCount),
                                tone = KiyoriSemanticTone.RED,
                                showDot = true,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onAction(KiyoriDataSettingsAction.OPEN_BACKUP) },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.kiyori_data_settings_backup_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FilledTonalButton(
                            onClick = { onAction(KiyoriDataSettingsAction.OPEN_CHAT_HISTORY) },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.ki_data_action_history),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        items(kiyoriDataSettingsGroups, key = KiyoriNavigationSettingsGroupSpec<KiyoriDataSettingsAction>::titleRes) { group ->
            KiyoriSettingsGroupSection(
                title = stringResource(group.titleRes),
                description = stringResource(group.descriptionRes),
            ) {
                group.entries.forEachIndexed { index, entry ->
                    val value = when (entry.action) {
                        KiyoriDataSettingsAction.OPEN_BACKUP ->
                            if (totalBackupFiles > 0) stringResource(R.string.kiyori_data_settings_local_backups, totalBackupFiles) else null
                        KiyoriDataSettingsAction.OPEN_CHAT_HISTORY -> chatSummary
                    }
                    KiyoriSettingsRow(
                        title = stringResource(entry.titleRes),
                        description = stringResource(entry.descriptionRes),
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = entry.icon,
                        iconTone = entry.iconTone,
                        value = value,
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
        item(key = "account_privacy_note") {
            val colors = LocalKiyoriSettingsColors.current
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
                border = BorderStroke(0.6.dp, colors.divider),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = colors.secondaryText,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.kiyori_account_connected_services_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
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
