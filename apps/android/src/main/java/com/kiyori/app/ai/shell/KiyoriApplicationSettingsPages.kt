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
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.data.backup.BackupDirectoryStats
import com.kiyori.data.backup.scanBackupDirectoryStats
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.KiyoriBangumiAccountRow
import com.kiyori.integration.ai.KiyoriGitHubAccountRow
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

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

internal enum class KiyoriAppearanceSettingsAction {
    OPEN_GLOBAL_FONT,
    OPEN_LANGUAGE,
    OPEN_CHAT_APPEARANCE,
}

internal val kiyoriAppearanceSettingsGroups =
    listOf(
        KiyoriNavigationSettingsGroupSpec(
            titleRes = R.string.appearance_group_text_lang,
            descriptionRes = R.string.appearance_row_global_font_desc,
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.appearance_row_global_font,
                        descriptionRes = R.string.appearance_row_global_font_desc,
                        icon = Icons.Outlined.FormatSize,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT,
                    ),
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.kiyori_appearance_settings_language_title,
                        descriptionRes = R.string.kiyori_appearance_settings_language_desc,
                        icon = Icons.Outlined.Language,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriAppearanceSettingsAction.OPEN_LANGUAGE,
                    ),
                ),
        ),
        KiyoriNavigationSettingsGroupSpec(
            titleRes = R.string.appearance_group_related,
            descriptionRes = R.string.appearance_row_chat_appearance_link_desc,
            entries =
                listOf(
                    KiyoriNavigationSettingsEntrySpec(
                        titleRes = R.string.appearance_row_chat_appearance_link,
                        descriptionRes = R.string.appearance_row_chat_appearance_link_desc,
                        icon = Icons.Outlined.Palette,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        action = KiyoriAppearanceSettingsAction.OPEN_CHAT_APPEARANCE,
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
    OPEN_CODEX,
    OPEN_ANTIGRAVITY,
    OPEN_DEEPSEEK,
    OPEN_DOUBAO,
    OPEN_GITHUB,
    OPEN_BILIBILI,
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
                        icon = Icons.Outlined.Backup,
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
                        icon = Icons.Outlined.History,
                        iconTone = KiyoriSemanticTone.BLUE,
                        action = KiyoriDataSettingsAction.OPEN_CHAT_HISTORY,
                    ),
                ),
        ),
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriAppearanceSettingsPage(
    onAction: (KiyoriAppearanceSettingsAction) -> Unit,
    showChatAppearanceLink: Boolean = true,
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
    val fontScale by preferencesManager.fontScale.collectAsState(initial = 1.0f)
    val statusBarHidden by preferencesManager.statusBarHidden.collectAsState(initial = false)
    val enableNavigationAnimation by displayPreferencesManager.enableNavigationAnimation.collectAsState(initial = true)
    val showFpsCounter by displayPreferencesManager.showFpsCounter.collectAsState(initial = false)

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
    val fontScaleLabel = "${(fontScale * 100f).roundToInt()}%"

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
            KiyoriHubSettingsSection(
                title = stringResource(R.string.appearance_group_theme),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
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
            }
        }

        item(key = "appearance_text_and_language") {
            KiyoriHubSettingsSection(
                title = stringResource(R.string.appearance_group_text_lang),
            ) {
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.appearance_row_global_font),
                    subtitle = stringResource(R.string.appearance_row_global_font_desc),
                    value = fontScaleLabel,
                    icon = Icons.Outlined.FormatSize,
                    tinted = false,
                    onClick = { onAction(KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT) },
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.kiyori_appearance_settings_language_title),
                    subtitle = stringResource(R.string.kiyori_appearance_settings_language_desc),
                    value = currentLanguageLabel,
                    icon = Icons.Outlined.Language,
                    tinted = false,
                    onClick = { onAction(KiyoriAppearanceSettingsAction.OPEN_LANGUAGE) },
                )
            }
        }

        item(key = "appearance_display_and_motion") {
            KiyoriHubSettingsSection(
                title = stringResource(R.string.appearance_group_display_motion),
            ) {
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.theme_statusbar_hidden),
                    subtitle = stringResource(R.string.theme_statusbar_hidden_desc),
                    checked = statusBarHidden,
                    onCheckedChange = { hidden ->
                        scope.launch { preferencesManager.saveThemeSettings(statusBarHidden = hidden) }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.enable_navigation_animation),
                    subtitle = stringResource(R.string.enable_navigation_animation_description),
                    checked = enableNavigationAnimation,
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferencesManager.saveDisplaySettings(enableNavigationAnimation = enabled) }
                    },
                )
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.show_fps_counter),
                    subtitle = stringResource(R.string.show_fps_counter_description),
                    checked = showFpsCounter,
                    onCheckedChange = { enabled ->
                        scope.launch { displayPreferencesManager.saveDisplaySettings(showFpsCounter = enabled) }
                    },
                )
            }
        }

        if (showChatAppearanceLink) {
            item(key = "appearance_related_chat") {
                KiyoriHubSettingsSection(
                    title = stringResource(R.string.appearance_group_related),
                ) {
                    KiyoriHubSettingsRow(
                        title = stringResource(R.string.appearance_row_chat_appearance_link),
                        subtitle = stringResource(R.string.appearance_row_chat_appearance_link_desc),
                        icon = Icons.Outlined.Palette,
                        tinted = false,
                        onClick = { onAction(KiyoriAppearanceSettingsAction.OPEN_CHAT_APPEARANCE) },
                    )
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
            val counts = stringResource(
                R.string.kiyori_data_settings_overview_counts,
                visibleChatCount,
                totalBackupFiles,
            )
            // Use the standard borderless grouped section card for data overview instead of a duplicated hero card.
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_data_settings_overview),
                description = "",
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KiyoriSemanticIconBadge(
                        imageVector = Icons.Outlined.CloudDone,
                        tone = if (unreadableDirCount > 0) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.GREEN,
                        contentDescription = null,
                        containerSize = 36.dp,
                        iconSize = 19.dp,
                        toneIsAuthoritative = true,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (latestBackupTimeLabel == null) counts else stringResource(
                                R.string.kiyori_data_settings_overview_snapshot,
                                counts,
                                latestBackupTimeLabel,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.primaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (unreadableDirCount > 0) {
                            Text(
                                text = stringResource(R.string.ki_data_pill_unreadable, unreadableDirCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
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
        item(key = "ai_engines_group") {
            KiyoriAccountDirectoryGroup(
                title = stringResource(R.string.kiyori_account_group_ai_engines),
            ) {
                KiyoriCodexAccountRow(
                    onClick = { onAction(KiyoriAccountCenterAction.OPEN_CODEX) },
                )
                KiyoriAccountDirectoryDivider()
                AntigravityAccountRow { onAction(KiyoriAccountCenterAction.OPEN_ANTIGRAVITY) }
                KiyoriAccountDirectoryDivider()
                KiyoriDeepSeekAccountRow(
                    onClick = { onAction(KiyoriAccountCenterAction.OPEN_DEEPSEEK) },
                )
                KiyoriAccountDirectoryDivider()
                KiyoriDoubaoAccountRow(
                    onClick = { onAction(KiyoriAccountCenterAction.OPEN_DOUBAO) },
                )
            }
        }
        item(key = "app_services_group") {
            KiyoriAccountDirectoryGroup(
                title = stringResource(R.string.kiyori_account_group_app_services),
            ) {
                KiyoriGitHubAccountRow(
                    onClick = { onAction(KiyoriAccountCenterAction.OPEN_GITHUB) },
                )
                KiyoriAccountDirectoryDivider()
                KiyoriBilibiliAccountRow(
                    onClick = { onAction(KiyoriAccountCenterAction.OPEN_BILIBILI) },
                )
                KiyoriAccountDirectoryDivider()
                KiyoriBangumiAccountRow(
                    onClick = { onAction(KiyoriAccountCenterAction.OPEN_BANGUMI) },
                )
            }
        }
        item(key = "account_privacy_note") {
            KiyoriAccountFooterNote(
                text = stringResource(R.string.kiyori_account_isolated_auth_note),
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
