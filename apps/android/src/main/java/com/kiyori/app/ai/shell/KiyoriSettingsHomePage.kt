package com.kiyori.app.ai.shell

import androidx.annotation.StringRes
import com.kiyori.design.theme.KiyoriAppAccent
import com.kiyori.design.theme.KiyoriAccentSource
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.design.theme.resolveKiyoriGroupedRowContour
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.AgreementPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriSettingsSectionIconPalette
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kiyori.design.theme.resolveSettingsSectionIconColors
import com.kiyori.design.theme.toSectionIconPalette
import com.kiyori.platform.network.KiyoriMihomoRuntimePhase
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkProxyStoreState
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.launch

internal data class KiyoriSettingsHomeEntry(
    val title: String,
    val icon: ImageVector,
    val iconPalette: KiyoriSettingsHomeIconPalette,
    val action: KiyoriSettingsHomeAction = KiyoriSettingsHomeAction.NONE,
    @StringRes val titleRes: Int? = null,
    val semanticPalette: KiyoriSettingsSectionIconPalette? = null,
)

internal enum class KiyoriSettingsHomeAction {
    NONE,
    OPEN_ACCOUNT_CONNECTIONS,
    OPEN_AI_ASSISTANT,
    OPEN_VOICE_CENTER,
    OPEN_BROWSER_SETTINGS,
    OPEN_DOWNLOAD_SETTINGS,
    OPEN_PLAYER_SETTINGS,
    OPEN_MUSIC_SETTINGS,
    OPEN_READING_SETTINGS,
    OPEN_FILE_MANAGER_SETTINGS,
    OPEN_MINI_APP_SETTINGS,
    OPEN_AD_BLOCK_SETTINGS,
    OPEN_APPEARANCE_SETTINGS,
    OPEN_STORAGE_PATHS,
    OPEN_DATA_SETTINGS,
    OPEN_PERMISSIONS,
    OPEN_NETWORK_PROXY,
    OPEN_LOG_CONSOLE,
    OPEN_ONBOARDING_REVIEW,
    OPEN_ABOUT_KIYORI,
    OPEN_MORE_FEATURES,
}

internal enum class KiyoriSettingsQuickTheme {
    FOLLOW_SYSTEM,
    LIGHT,
    DARK,
}

internal const val KIYORI_SETTINGS_THEME_MENU_WIDTH_DP = 156
// 用户明确固定：首页入口原几何 34dp 图标 + 上下各 10dp。不得随详情密度调整。
internal const val KIYORI_SETTINGS_HOME_ROW_HEIGHT_DP = 52

internal fun resolveKiyoriSettingsQuickTheme(
    useSystemTheme: Boolean,
    themeMode: String,
): KiyoriSettingsQuickTheme =
    if (useSystemTheme) {
        KiyoriSettingsQuickTheme.FOLLOW_SYSTEM
    } else {
        when (themeMode) {
            UserPreferencesManager.THEME_MODE_LIGHT -> KiyoriSettingsQuickTheme.LIGHT
            UserPreferencesManager.THEME_MODE_DARK -> KiyoriSettingsQuickTheme.DARK
            else -> error("Unsupported theme mode: $themeMode")
        }
    }

internal fun resolveKiyoriSettingsEffectiveDarkTheme(
    useSystemTheme: Boolean,
    themeMode: String,
    systemDarkTheme: Boolean,
): Boolean =
    if (useSystemTheme) {
        systemDarkTheme
    } else {
        when (themeMode) {
            UserPreferencesManager.THEME_MODE_LIGHT -> false
            UserPreferencesManager.THEME_MODE_DARK -> true
            else -> error("Unsupported theme mode: $themeMode")
        }
    }

internal data class KiyoriSettingsHomeSectionSpec(
    val id: String,
    val title: String,
    val entries: List<KiyoriSettingsHomeEntry>,
)

/**
 * 设置首页唯一事实源信息架构（5 组共 19 项，无外置分组小标题，首页展示、详情页顶栏标题与全局搜索目录统一消费）：
 * 1. 账号、智能体、工具箱
 * 2. 浏览器、下载器、文件管理、广告拦截
 * 3. 阅读、音乐、视频、语音
 * 4. 界面、权限、存储路径、数据管理
 * 5. 日志、网络代理、使用引导、关于Kiyori
 */
internal val kiyoriSettingsHomeSections: List<KiyoriSettingsHomeSectionSpec> =
    listOf(
        KiyoriSettingsHomeSectionSpec(
            id = "core",
            title = "",
            entries = listOf(
                KiyoriSettingsHomeEntry(
                    title = "账号",
                    titleRes = R.string.kiyori_account_settings_title,
                    icon = Icons.Outlined.AccountCircle,
                    iconPalette = KiyoriSettingsHomeIconPalette.ACCOUNT_CONNECTION,
                    action = KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.ACCOUNT_CONNECTION,
                ),
                KiyoriSettingsHomeEntry(
                    title = "智能体",
                    titleRes = R.string.agent_settings_title,
                    icon = KiyoriActionIcons.aiAssistant,
                    iconPalette = KiyoriSettingsHomeIconPalette.AI_ASSISTANT,
                    action = KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT,
                    semanticPalette = KiyoriSettingsSectionIconPalette.AI_ASSISTANT,
                ),
                KiyoriSettingsHomeEntry(
                    title = "工具箱",
                    icon = Icons.Outlined.Apps,
                    iconPalette = KiyoriSettingsHomeIconPalette.MINI_APP,
                    action = KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.MINI_APP,
                ),
            ),
        ),
        KiyoriSettingsHomeSectionSpec(
            id = "web_and_files",
            title = "",
            entries = listOf(
                KiyoriSettingsHomeEntry(
                    title = KIYORI_BROWSER_SETTINGS_PAGE_TITLE,
                    icon = Icons.Outlined.Language,
                    iconPalette = KiyoriSettingsHomeIconPalette.BROWSER,
                    action = KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.BROWSER,
                ),
                KiyoriSettingsHomeEntry(
                    title = KIYORI_DOWNLOAD_SETTINGS_PAGE_TITLE,
                    icon = Icons.Outlined.Download,
                    iconPalette = KiyoriSettingsHomeIconPalette.DOWNLOADS,
                    action = KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.DOWNLOADS,
                ),
                KiyoriSettingsHomeEntry(
                    title = KIYORI_FILE_MANAGER_SETTINGS_PAGE_TITLE,
                    icon = Icons.Outlined.Folder,
                    iconPalette = KiyoriSettingsHomeIconPalette.FILE_MANAGER,
                    action = KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.FILE_MANAGER,
                ),
                KiyoriSettingsHomeEntry(
                    title = KIYORI_AD_BLOCK_SETTINGS_PAGE_TITLE,
                    icon = Icons.Outlined.Shield,
                    iconPalette = KiyoriSettingsHomeIconPalette.AD_BLOCKER,
                    action = KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.AD_BLOCKER,
                ),
            ),
        ),
        KiyoriSettingsHomeSectionSpec(
            id = "media_and_voice",
            title = "",
            entries = listOf(
                KiyoriSettingsHomeEntry(
                    title = "阅读",
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    iconPalette = KiyoriSettingsHomeIconPalette.AD_BLOCKER,
                    action = KiyoriSettingsHomeAction.OPEN_READING_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.READING,
                ),
                KiyoriSettingsHomeEntry(
                    title = "音乐",
                    icon = Icons.Outlined.Audiotrack,
                    iconPalette = KiyoriSettingsHomeIconPalette.MUSIC_PLAYER,
                    action = KiyoriSettingsHomeAction.OPEN_MUSIC_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.MUSIC_PLAYER,
                ),
                KiyoriSettingsHomeEntry(
                    title = KIYORI_PLAYER_SETTINGS_PAGE_TITLE,
                    icon = Icons.Outlined.PlayCircle,
                    iconPalette = KiyoriSettingsHomeIconPalette.VIDEO_PLAYER,
                    action = KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.VIDEO_PLAYER,
                ),
                KiyoriSettingsHomeEntry(
                    title = KIYORI_VOICE_CENTER_PAGE_TITLE,
                    icon = Icons.Outlined.GraphicEq,
                    iconPalette = KiyoriSettingsHomeIconPalette.APPEARANCE,
                    action = KiyoriSettingsHomeAction.OPEN_VOICE_CENTER,
                    semanticPalette = KiyoriSettingsSectionIconPalette.VOICE,
                ),
            ),
        ),
        KiyoriSettingsHomeSectionSpec(
            id = "system_and_data",
            title = "",
            entries = listOf(
                KiyoriSettingsHomeEntry(
                    title = "界面",
                    titleRes = R.string.kiyori_appearance_settings_title,
                    icon = Icons.Outlined.Palette,
                    iconPalette = KiyoriSettingsHomeIconPalette.APPEARANCE,
                    action = KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.APPEARANCE,
                ),
                KiyoriSettingsHomeEntry(
                    title = "权限",
                    icon = Icons.Outlined.Security,
                    iconPalette = KiyoriSettingsHomeIconPalette.FILE_MANAGER,
                    action = KiyoriSettingsHomeAction.OPEN_PERMISSIONS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.PERMISSIONS,
                ),
                KiyoriSettingsHomeEntry(
                    title = "存储路径",
                    icon = Icons.Outlined.Storage,
                    iconPalette = KiyoriSettingsHomeIconPalette.DOWNLOADS,
                    action = KiyoriSettingsHomeAction.OPEN_STORAGE_PATHS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.STORAGE_PATHS,
                ),
                KiyoriSettingsHomeEntry(
                    title = "数据管理",
                    titleRes = R.string.kiyori_data_settings_title,
                    icon = Icons.Outlined.Backup,
                    iconPalette = KiyoriSettingsHomeIconPalette.DATA_BACKUP,
                    action = KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS,
                    semanticPalette = KiyoriSettingsSectionIconPalette.DATA_BACKUP,
                ),
            ),
        ),
        KiyoriSettingsHomeSectionSpec(
            id = "diagnostics_and_about",
            title = "",
            entries = listOf(
                KiyoriSettingsHomeEntry(
                    title = "日志",
                    icon = Icons.Outlined.BugReport,
                    iconPalette = KiyoriSettingsHomeIconPalette.MORE_FEATURES,
                    action = KiyoriSettingsHomeAction.OPEN_LOG_CONSOLE,
                    semanticPalette = KiyoriSettingsSectionIconPalette.LOG_CENTER,
                ),
                KiyoriSettingsHomeEntry(
                    title = "网络代理",
                    icon = Icons.Outlined.VpnKey,
                    iconPalette = KiyoriSettingsHomeIconPalette.MORE_FEATURES,
                    action = KiyoriSettingsHomeAction.OPEN_NETWORK_PROXY,
                    semanticPalette = KiyoriSettingsSectionIconPalette.NETWORK_PROXY,
                ),
                KiyoriSettingsHomeEntry(
                    title = "使用引导",
                    icon = Icons.Outlined.AutoAwesome,
                    iconPalette = KiyoriSettingsHomeIconPalette.AI_ASSISTANT,
                    action = KiyoriSettingsHomeAction.OPEN_ONBOARDING_REVIEW,
                    semanticPalette = KiyoriSettingsSectionIconPalette.ONBOARDING,
                ),
                KiyoriSettingsHomeEntry(
                    title = "关于Kiyori",
                    icon = Icons.Outlined.Info,
                    iconPalette = KiyoriSettingsHomeIconPalette.ACCOUNT_CONNECTION,
                    action = KiyoriSettingsHomeAction.OPEN_ABOUT_KIYORI,
                    semanticPalette = KiyoriSettingsSectionIconPalette.ABOUT,
                ),
            ),
        ),
    )

private val sectionEntriesByAction: Map<KiyoriSettingsHomeAction, KiyoriSettingsHomeEntry> =
    kiyoriSettingsHomeSections.flatMap(KiyoriSettingsHomeSectionSpec::entries)
        .associateBy(KiyoriSettingsHomeEntry::action)

private fun sectionEntry(action: KiyoriSettingsHomeAction): KiyoriSettingsHomeEntry =
    requireNotNull(sectionEntriesByAction[action]) { "Missing settings home section entry for $action" }

/**
 * 历史 4x3 设置分组的兼容投影：直接从唯一事实源 [kiyoriSettingsHomeSections] 投影，
 * 不再独立维护第二套目录。设置首页与全局搜索目录统一消费 [kiyoriSettingsHomeSections]。
 */
internal val kiyoriSettingsHomeGroups: List<List<KiyoriSettingsHomeEntry>> =
    listOf(
        listOf(
            sectionEntry(KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS),
            sectionEntry(KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT),
            sectionEntry(KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS),
        ),
        listOf(
            sectionEntry(KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS),
            sectionEntry(KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS),
            sectionEntry(KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS),
        ),
        listOf(
            sectionEntry(KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS),
            sectionEntry(KiyoriSettingsHomeAction.OPEN_MUSIC_SETTINGS),
            sectionEntry(KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS),
        ),
        listOf(
            sectionEntry(KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS),
            sectionEntry(KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS),
            KiyoriSettingsHomeEntry(
                title = "更多功能",
                icon = Icons.Outlined.Widgets,
                iconPalette = KiyoriSettingsHomeIconPalette.MORE_FEATURES,
                action = KiyoriSettingsHomeAction.OPEN_MORE_FEATURES,
                semanticPalette = KiyoriSettingsSectionIconPalette.MORE_FEATURES,
            ),
        ),
    )

internal fun formatKiyoriSettingsProxySummary(
    storeState: KiyoriNetworkProxyStoreState,
    runtimePhase: KiyoriMihomoRuntimePhase,
    externalRouteActive: Boolean,
): String? {
    val config = (storeState as? KiyoriNetworkProxyStoreState.Ready)?.config ?: return null
    return when {
        config.subscriptions.isEmpty() -> "未配置"
        !config.enabled -> "已关闭"
        externalRouteActive -> "系统接管"
        runtimePhase == KiyoriMihomoRuntimePhase.RUNNING -> "运行中"
        runtimePhase == KiyoriMihomoRuntimePhase.ERROR -> "异常"
        else -> "已开启"
    }
}

internal fun formatKiyoriSettingsAppearanceSummary(
    appearanceConfig: KiyoriGlobalAppearanceConfig,
    quickTheme: KiyoriSettingsQuickTheme,
    languageLabel: String,
): String {
    val activePack = KiyoriThemePack.builtInById(appearanceConfig.activeThemePackId)
    val styleLabel = when {
        activePack != null -> activePack.displayName("zh")
        appearanceConfig.activeThemePackId != null -> "自定义主题包"
        appearanceConfig.accentSource == KiyoriAccentSource.CUSTOM -> "自定义色相"
        appearanceConfig.accentSource == KiyoriAccentSource.WALLPAPER -> "壁纸取色"
        else -> KiyoriAppAccent.preset(appearanceConfig.accentPresetId).labelZh
    }
    val modeLabel = when (quickTheme) {
        KiyoriSettingsQuickTheme.FOLLOW_SYSTEM -> "自动"
        KiyoriSettingsQuickTheme.LIGHT -> "浅色"
        KiyoriSettingsQuickTheme.DARK -> "深色"
    }
    return listOf(styleLabel, modeLabel, languageLabel)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}

@Composable
internal fun KiyoriSettingsHomePage(
    onOpenSearch: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenAccountConnections: () -> Unit,
    onOpenAiAssistant: () -> Unit,
    onOpenMiniAppSettings: () -> Unit,
    onOpenAdBlockSettings: () -> Unit,
    onOpenBrowserSettings: () -> Unit,
    onOpenDownloadSettings: () -> Unit,
    onOpenPlayerSettings: () -> Unit,
    onOpenMusicSettings: () -> Unit,
    onOpenFileManagerSettings: () -> Unit,
    onOpenAppearanceSettings: () -> Unit,
    onOpenDataSettings: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
    onOpenVoiceCenter: () -> Unit = {},
    onOpenReadingSettings: () -> Unit = {},
    onOpenStoragePaths: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onOpenNetworkProxy: () -> Unit = {},
    onOpenLogConsole: () -> Unit = {},
    onOpenOnboardingReview: () -> Unit = {},
    onOpenAbout: (() -> Unit)? = null,
    onOpenOpenSourceLicenses: () -> Unit = {},
    onOpenUserAgreement: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {},
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    BackHandler(enabled = onBack != null) {
        onBack?.invoke()
    }
    KiyoriSettingsTheme {
        val context = LocalContext.current
        val preferencesManager =
            remember(context) { UserPreferencesManager.getInstance(context.applicationContext) }
        val proxyManager = remember(context) { KiyoriNetworkProxyManager.getInstance(context) }
        val proxyStoreState by proxyManager.configState.collectAsState()
        val proxyRuntimeState by proxyManager.runtimeState.collectAsState()
        val externalRouteState by proxyManager.externalNetworkRouteState.collectAsState()
        val useSystemTheme by preferencesManager.useSystemTheme.collectAsState(initial = false)
        val themeMode by
            preferencesManager.themeMode.collectAsState(
                initial = UserPreferencesManager.THEME_MODE_LIGHT,
            )
        val appearanceConfig by
            preferencesManager.globalAppearanceConfigFlow.collectAsState(
                initial = KiyoriGlobalAppearanceConfig(),
            )
        val systemDarkTheme = isSystemInDarkTheme()
        val effectiveDarkTheme =
            resolveKiyoriSettingsEffectiveDarkTheme(
                useSystemTheme = useSystemTheme,
                themeMode = themeMode,
                systemDarkTheme = systemDarkTheme,
            )
        val selectedQuickTheme =
            resolveKiyoriSettingsQuickTheme(
                useSystemTheme = useSystemTheme,
                themeMode = themeMode,
            )
        val preferredLanguageCode = remember(context) { LocaleUtils.getPreferredLanguageCode(context) }
        val resolvedLanguageCode = remember(context) { LocaleUtils.getCurrentLanguage(context) }
        val supportedLanguages = remember { LocaleUtils.getSupportedLanguages() }
        val languageLabel = remember(preferredLanguageCode, resolvedLanguageCode, supportedLanguages) {
            val code = if (preferredLanguageCode == LocaleUtils.LanguageCodes.AUTO) {
                resolvedLanguageCode
            } else {
                preferredLanguageCode
            }
            supportedLanguages.firstOrNull { it.code == code }?.nativeName ?: code
        }
        val appearanceSummary = remember(appearanceConfig, selectedQuickTheme, languageLabel) {
            formatKiyoriSettingsAppearanceSummary(
                appearanceConfig = appearanceConfig,
                quickTheme = selectedQuickTheme,
                languageLabel = languageLabel,
            )
        }
        val proxySummary = remember(proxyStoreState, proxyRuntimeState.phase, externalRouteState) {
            formatKiyoriSettingsProxySummary(
                storeState = proxyStoreState,
                runtimePhase = proxyRuntimeState.phase,
                externalRouteActive = externalRouteState.isActiveForApp,
            )
        }
        val versionName = remember(context) {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0)?.versionName }
                .getOrNull()
                ?.takeIf(String::isNotBlank)
                ?: "0.1.0"
        }
        val scope = rememberCoroutineScope()
        var showThemeMenu by remember { mutableStateOf(false) }
        var showAboutSheet by remember { mutableStateOf(false) }
        KiyoriCollapsingSettingsPage(
            title = "设置",
            onBack = onBack ?: {},
            navigationIconVisible = onBack != null,
            collapseOnScroll = true,
            headerActionWidth = (KiyoriTopBarGeometry.action * 2).dp,
            headerAction = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KiyoriSettingsHeaderAction(R.drawable.ic_kiyori_settings_header_scan, "扫一扫", KiyoriIconRole.SCANNER, onOpenScanner)
                    KiyoriSettingsThemeShortcut(
                        effectiveDarkTheme = effectiveDarkTheme,
                        selectedQuickTheme = selectedQuickTheme,
                        expanded = showThemeMenu,
                        onExpandedChange = { showThemeMenu = it },
                        onSelect = { selection ->
                            showThemeMenu = false
                            scope.launch {
                                when (selection) {
                                    KiyoriSettingsQuickTheme.FOLLOW_SYSTEM ->
                                        preferencesManager.saveThemeSettings(useSystemTheme = true)
                                    KiyoriSettingsQuickTheme.LIGHT ->
                                        preferencesManager.saveThemeSettings(
                                            themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
                                            useSystemTheme = false,
                                        )
                                    KiyoriSettingsQuickTheme.DARK ->
                                        preferencesManager.saveThemeSettings(
                                            themeMode = UserPreferencesManager.THEME_MODE_DARK,
                                            useSystemTheme = false,
                                        )
                                }
                            }
                        },
                    )
                }
            },
            bottomContentPadding = bottomContentPadding,
            modifier = modifier,
        ) {
            item(key = "settings_home_search_capsule") {
                Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
                    KiyoriHubSearchCapsule(
                        placeholder = "搜索设置",
                        onClick = onOpenSearch,
                    )
                }
            }
            items(
                items = kiyoriSettingsHomeSections,
                key = { section -> "settings_home_section_${section.id}" },
                contentType = { "settings_group_card" },
            ) { section ->
                KiyoriSettingsHomeGroupCard(
                    sectionTitle = section.title,
                    entries = section.entries,
                    appearanceSummary = appearanceSummary,
                    proxySummary = proxySummary,
                    aboutSummary = "v$versionName",
                    onOpenAccountConnections = onOpenAccountConnections,
                    onOpenAiAssistant = onOpenAiAssistant,
                    onOpenVoiceCenter = onOpenVoiceCenter,
                    onOpenMiniAppSettings = onOpenMiniAppSettings,
                    onOpenAdBlockSettings = onOpenAdBlockSettings,
                    onOpenBrowserSettings = onOpenBrowserSettings,
                    onOpenDownloadSettings = onOpenDownloadSettings,
                    onOpenPlayerSettings = onOpenPlayerSettings,
                    onOpenMusicSettings = onOpenMusicSettings,
                    onOpenReadingSettings = onOpenReadingSettings,
                    onOpenFileManagerSettings = onOpenFileManagerSettings,
                    onOpenAppearanceSettings = onOpenAppearanceSettings,
                    onOpenStoragePaths = onOpenStoragePaths,
                    onOpenDataSettings = onOpenDataSettings,
                    onOpenPermissions = onOpenPermissions,
                    onOpenNetworkProxy = onOpenNetworkProxy,
                    onOpenLogConsole = onOpenLogConsole,
                    onOpenOnboardingReview = onOpenOnboardingReview,
                    onOpenAbout = {
                        if (onOpenAbout != null) {
                            onOpenAbout()
                        } else {
                            showAboutSheet = true
                        }
                    },
                    onOpenMoreFeatures = onOpenMoreFeatures,
                )
            }
        }
        if (showAboutSheet) {
            KiyoriSettingsAboutSheet(
                versionName = versionName,
                packageName = context.packageName,
                onDismiss = { showAboutSheet = false },
                onOpenOpenSourceLicenses = {
                    showAboutSheet = false
                    onOpenOpenSourceLicenses()
                },
                onOpenUserAgreement = {
                    showAboutSheet = false
                    onOpenUserAgreement()
                },
                onOpenPrivacyPolicy = {
                    showAboutSheet = false
                    onOpenPrivacyPolicy()
                },
            )
        }
    }
}

/**
 * 统一「关于 Kiyori」独立路由页（供 [com.kiyori.capability.settings.navigation.KiyoriSettingsRoute.ABOUT] 使用），
 * 与首页关于抽屉共享同一版本与法律声明区块，确保首页与设置搜索命中完全一致的目标体验。
 */
@Composable
internal fun KiyoriSettingsAboutPage(
    onBack: () -> Unit,
    onOpenOpenSourceLicenses: () -> Unit,
    onOpenUserAgreement: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenOnboardingReview: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0)?.versionName }
            .getOrNull()
            ?.takeIf(String::isNotBlank)
            ?: "0.1.0"
    }
    KiyoriCollapsingSettingsPage(
        title = "关于Kiyori",
        onBack = onBack,
        modifier = modifier,
    ) {
        item(key = "about_sections") {
            KiyoriSettingsAboutSections(
                versionName = versionName,
                packageName = context.packageName,
                onOpenOpenSourceLicenses = onOpenOpenSourceLicenses,
                onOpenUserAgreement = onOpenUserAgreement,
                onOpenPrivacyPolicy = onOpenPrivacyPolicy,
                onOpenOnboardingReview = onOpenOnboardingReview,
            )
        }
    }
}

@Composable
private fun KiyoriSettingsAboutSheet(
    versionName: String,
    packageName: String,
    onDismiss: () -> Unit,
    onOpenOpenSourceLicenses: () -> Unit,
    onOpenUserAgreement: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.64f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "关于Kiyori",
            onClose = dismissDrawer,
        ) {
            KiyoriSettingsAboutSections(
                versionName = versionName,
                packageName = packageName,
                onOpenOpenSourceLicenses = onOpenOpenSourceLicenses,
                onOpenUserAgreement = onOpenUserAgreement,
                onOpenPrivacyPolicy = onOpenPrivacyPolicy,
            )
        }
    }
}

@Composable
private fun KiyoriSettingsAboutSections(
    versionName: String,
    packageName: String,
    onOpenOpenSourceLicenses: () -> Unit,
    onOpenUserAgreement: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenOnboardingReview: (() -> Unit)? = null,
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KiyoriSettingsSection(
            title = "版本信息",
            footer = "当前处于持续开发阶段，不接入第三方远程自动更新或公告推送。",
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Kiyori v$versionName（原生 Android 开发版）",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = colors.primaryText,
                )
                Text(
                    text = "应用包名：$packageName",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }

        KiyoriSettingsSection(
            title = "开源与法律",
        ) {
            if (onOpenOnboardingReview != null) {
                KiyoriSettingsRow(
                    title = "重新查看首次引导",
                    description = "随时回顾核心入口与功能分布，不影响现有配置与数据",
                    kind = KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.AutoAwesome,
                    iconTone = KiyoriSemanticTone.CYAN,
                    value = "共 6 页",
                    onClick = onOpenOnboardingReview,
                )
                KiyoriSettingsDivider()
            }
            KiyoriSettingsRow(
                title = "开源协议",
                description = "查看 Gradle、Rust 与原生闭环组件许可证正文及项目来源",
                kind = KiyoriSettingsRowKind.NAVIGATION,
                icon = Icons.Outlined.Code,
                iconTone = KiyoriSemanticTone.ORANGE,
                onClick = onOpenOpenSourceLicenses,
            )
            KiyoriSettingsDivider()
            KiyoriSettingsRow(
                title = "用户协议",
                description = "了解原生模块服务边界、高影响操作准则与责任分配说明",
                kind = KiyoriSettingsRowKind.NAVIGATION,
                icon = Icons.Outlined.Description,
                iconTone = KiyoriSemanticTone.BLUE,
                value = "v${AgreementPreferences.CURRENT_AGREEMENT_VERSION}",
                onClick = onOpenUserAgreement,
            )
            KiyoriSettingsDivider()
            KiyoriSettingsRow(
                title = "隐私政策",
                description = "了解本地存储、对外传输场景、加密边界与数据管理方式",
                kind = KiyoriSettingsRowKind.NAVIGATION,
                icon = Icons.Outlined.PrivacyTip,
                iconTone = KiyoriSemanticTone.PURPLE,
                value = "v${AgreementPreferences.CURRENT_AGREEMENT_VERSION}",
                onClick = onOpenPrivacyPolicy,
            )
        }
    }
}

@Composable
private fun KiyoriSettingsThemeShortcut(
    effectiveDarkTheme: Boolean,
    selectedQuickTheme: KiyoriSettingsQuickTheme,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (KiyoriSettingsQuickTheme) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val shortcutColor = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
    val shortcutLabel = if (effectiveDarkTheme) "深色主题" else "浅色主题"
    Box {
        com.kiyori.ui.components.KiyoriActionTooltip(shortcutLabel) {
            Box(
                modifier =
                    Modifier
                        .size(KiyoriTopBarGeometry.action.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onExpandedChange(!expanded) }
                        .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector =
                        if (effectiveDarkTheme) {
                            Icons.Outlined.DarkMode
                        } else {
                            Icons.Outlined.LightMode
                        },
                    contentDescription = shortcutLabel,
                    tint = shortcutColor,
                    modifier = Modifier.size(KiyoriTopBarGeometry.icon.dp),
                )
            }
        }
        val mistColors = kiyoriMistBackdropColors()
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            shape = KiyoriUiShapes.card,
            containerColor = mistColors.sheetFill,
            modifier = Modifier.width(KIYORI_SETTINGS_THEME_MENU_WIDTH_DP.dp),
        ) {
            KiyoriSettingsQuickTheme.entries.forEach { option ->
                val selected = option == selectedQuickTheme
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            color = colors.primaryText,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = option.icon,
                            contentDescription = null,
                            tint =
                                if (selected) {
                                    shortcutColor
                                } else {
                                    colors.secondaryText
                                },
                            modifier = Modifier.size(19.dp),
                        )
                    },
                    trailingIcon = {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "当前主题",
                                tint = shortcutColor,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                    onClick = { onSelect(option) },
                )
            }
        }
    }
}


private val KiyoriSettingsQuickTheme.label: String
    get() =
        when (this) {
            KiyoriSettingsQuickTheme.FOLLOW_SYSTEM -> "跟随系统"
            KiyoriSettingsQuickTheme.LIGHT -> "浅色模式"
            KiyoriSettingsQuickTheme.DARK -> "深色模式"
        }

private val KiyoriSettingsQuickTheme.icon: ImageVector
    get() =
        when (this) {
            KiyoriSettingsQuickTheme.FOLLOW_SYSTEM -> Icons.Outlined.BrightnessAuto
            KiyoriSettingsQuickTheme.LIGHT -> Icons.Outlined.LightMode
            KiyoriSettingsQuickTheme.DARK -> Icons.Outlined.DarkMode
        }

@Composable
private fun KiyoriSettingsHeaderAction(
    iconResId: Int,
    contentDescription: String,
    role: KiyoriIconRole,
    onClick: (() -> Unit)? = null,
) {
    val iconInk = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
    val interactionModifier =
        if (onClick == null) {
            Modifier.alpha(0.48f).semantics { disabled() }
        } else {
            Modifier.clickable(role = Role.Button, onClick = onClick)
        }
    com.kiyori.ui.components.KiyoriActionTooltip(contentDescription) {
        Box(
            modifier = Modifier.size(KiyoriTopBarGeometry.action.dp).clip(CircleShape).then(interactionModifier).padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconResId),
                contentDescription = contentDescription,
                tint = iconInk,
                modifier = Modifier.size(KiyoriTopBarGeometry.icon.dp),
            )
        }
    }
}

@Composable
private fun KiyoriSettingsHomeGroupCard(
    sectionTitle: String,
    entries: List<KiyoriSettingsHomeEntry>,
    appearanceSummary: String,
    proxySummary: String?,
    aboutSummary: String,
    onOpenAccountConnections: () -> Unit,
    onOpenAiAssistant: () -> Unit,
    onOpenVoiceCenter: () -> Unit,
    onOpenMiniAppSettings: () -> Unit,
    onOpenAdBlockSettings: () -> Unit,
    onOpenBrowserSettings: () -> Unit,
    onOpenDownloadSettings: () -> Unit,
    onOpenPlayerSettings: () -> Unit,
    onOpenMusicSettings: () -> Unit,
    onOpenReadingSettings: () -> Unit,
    onOpenFileManagerSettings: () -> Unit,
    onOpenAppearanceSettings: () -> Unit,
    onOpenStoragePaths: () -> Unit,
    onOpenDataSettings: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenNetworkProxy: () -> Unit,
    onOpenLogConsole: () -> Unit,
    onOpenOnboardingReview: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    KiyoriSettingsSection(
        title = sectionTitle.takeIf { it.isNotBlank() },
    ) {
        entries.forEachIndexed { index, entry ->
            val contour = resolveKiyoriGroupedRowContour(index, entries.size)
            val trailingSummary = when (entry.action) {
                KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS -> appearanceSummary
                KiyoriSettingsHomeAction.OPEN_NETWORK_PROXY -> proxySummary
                KiyoriSettingsHomeAction.OPEN_ABOUT_KIYORI -> aboutSummary
                else -> null
            }
            KiyoriSettingsHomeRow(
                entry = entry,
                trailingSummary = trailingSummary,
                rowShape = contour.toShape(),
                onOpenAccountConnections = onOpenAccountConnections,
                onOpenAiAssistant = onOpenAiAssistant,
                onOpenVoiceCenter = onOpenVoiceCenter,
                onOpenMiniAppSettings = onOpenMiniAppSettings,
                onOpenAdBlockSettings = onOpenAdBlockSettings,
                onOpenBrowserSettings = onOpenBrowserSettings,
                onOpenDownloadSettings = onOpenDownloadSettings,
                onOpenPlayerSettings = onOpenPlayerSettings,
                onOpenMusicSettings = onOpenMusicSettings,
                onOpenReadingSettings = onOpenReadingSettings,
                onOpenFileManagerSettings = onOpenFileManagerSettings,
                onOpenAppearanceSettings = onOpenAppearanceSettings,
                onOpenStoragePaths = onOpenStoragePaths,
                onOpenDataSettings = onOpenDataSettings,
                onOpenPermissions = onOpenPermissions,
                onOpenNetworkProxy = onOpenNetworkProxy,
                onOpenLogConsole = onOpenLogConsole,
                onOpenOnboardingReview = onOpenOnboardingReview,
                onOpenAbout = onOpenAbout,
                onOpenMoreFeatures = onOpenMoreFeatures,
            )
            if (index != entries.lastIndex) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 63.dp, end = 16.dp)
                            .height(KiyoriSurfaceTokens.outlineWidth)
                            .background(mistColors.rowDivider),
                )
            }
        }
    }
}

@Composable
private fun KiyoriSettingsHomeRow(
    entry: KiyoriSettingsHomeEntry,
    trailingSummary: String?,
    rowShape: androidx.compose.ui.graphics.Shape,
    onOpenAccountConnections: () -> Unit,
    onOpenAiAssistant: () -> Unit,
    onOpenVoiceCenter: () -> Unit,
    onOpenMiniAppSettings: () -> Unit,
    onOpenAdBlockSettings: () -> Unit,
    onOpenBrowserSettings: () -> Unit,
    onOpenDownloadSettings: () -> Unit,
    onOpenPlayerSettings: () -> Unit,
    onOpenMusicSettings: () -> Unit,
    onOpenReadingSettings: () -> Unit,
    onOpenFileManagerSettings: () -> Unit,
    onOpenAppearanceSettings: () -> Unit,
    onOpenStoragePaths: () -> Unit,
    onOpenDataSettings: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenNetworkProxy: () -> Unit,
    onOpenLogConsole: () -> Unit,
    onOpenOnboardingReview: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val isInteractive = entry.action != KiyoriSettingsHomeAction.NONE
    val interactionSource = remember { MutableInteractionSource() }
    val distinctIconColors =
        entry.semanticPalette?.resolveSettingsSectionIconColors()
            ?: entry.iconPalette.resolveSettingsHomeIconColors()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .alpha(if (isInteractive) 1f else 0.58f)
                .clip(rowShape)
                .kiyoriPressableScale(
                    interactionSource = interactionSource,
                    enabled = isInteractive,
                    inScrollable = true,
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true),
                    enabled = isInteractive,
                ) {
                    when (entry.action) {
                        KiyoriSettingsHomeAction.NONE -> Unit
                        KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS ->
                            onOpenAccountConnections()
                        KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT -> onOpenAiAssistant()
                        KiyoriSettingsHomeAction.OPEN_VOICE_CENTER -> onOpenVoiceCenter()
                        KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS -> onOpenBrowserSettings()
                        KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS -> onOpenDownloadSettings()
                        KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS -> onOpenPlayerSettings()
                        KiyoriSettingsHomeAction.OPEN_MUSIC_SETTINGS -> onOpenMusicSettings()
                        KiyoriSettingsHomeAction.OPEN_READING_SETTINGS -> onOpenReadingSettings()
                        KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS -> onOpenFileManagerSettings()
                        KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS -> onOpenMiniAppSettings()
                        KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS -> onOpenAdBlockSettings()
                        KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS ->
                            onOpenAppearanceSettings()
                        KiyoriSettingsHomeAction.OPEN_STORAGE_PATHS -> onOpenStoragePaths()
                        KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS -> onOpenDataSettings()
                        KiyoriSettingsHomeAction.OPEN_PERMISSIONS -> onOpenPermissions()
                        KiyoriSettingsHomeAction.OPEN_NETWORK_PROXY -> onOpenNetworkProxy()
                        KiyoriSettingsHomeAction.OPEN_LOG_CONSOLE -> onOpenLogConsole()
                        KiyoriSettingsHomeAction.OPEN_ONBOARDING_REVIEW -> onOpenOnboardingReview()
                        KiyoriSettingsHomeAction.OPEN_ABOUT_KIYORI -> onOpenAbout()
                        KiyoriSettingsHomeAction.OPEN_MORE_FEATURES -> onOpenMoreFeatures()
                    }
                }
                .semantics {
                    if (!isInteractive) {
                        disabled()
                    }
                }
                // 保留默认密度；大字体和长名称必须能够增高，避免固定行高裁切文字。
                .heightIn(min = KIYORI_SETTINGS_HOME_ROW_HEIGHT_DP.dp)
                .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.kiyori.ui.components.KiyoriSettingsIconBadge(
            icon = entry.icon,
            colorsOverride = distinctIconColors,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = entry.titleRes?.let { stringResource(it) } ?: entry.title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Normal,
            color = colors.primaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailingSummary.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailingSummary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(max = 176.dp),
            )
        }
        if (isInteractive) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.mutedIcon,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
