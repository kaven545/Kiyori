package com.kiyori.app.ai.shell

import androidx.annotation.StringRes
import com.kiyori.design.theme.KiyoriSurfaceTokens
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Shield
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveKiyoriSettingsThemeShortcutIconColor
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriFolderIcon
import kotlinx.coroutines.launch

internal data class KiyoriSettingsHomeEntry(
    val title: String,
    val icon: ImageVector,
    val iconPalette: KiyoriSettingsHomeIconPalette,
    val action: KiyoriSettingsHomeAction = KiyoriSettingsHomeAction.NONE,
    @StringRes val titleRes: Int? = null,
)

internal enum class KiyoriSettingsHomeAction {
    NONE,
    OPEN_ACCOUNT_CONNECTIONS,
    OPEN_AI_ASSISTANT,
    OPEN_BROWSER_SETTINGS,
    OPEN_DOWNLOAD_SETTINGS,
    OPEN_PLAYER_SETTINGS,
    OPEN_MUSIC_SETTINGS,
    OPEN_FILE_MANAGER_SETTINGS,
    OPEN_MINI_APP_SETTINGS,
    OPEN_AD_BLOCK_SETTINGS,
    OPEN_APPEARANCE_SETTINGS,
    OPEN_DATA_SETTINGS,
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

internal val kiyoriSettingsHomeGroups =
    listOf(
        listOf(
            KiyoriSettingsHomeEntry(
                "我的账号",
                Icons.Outlined.AccountCircle,
                KiyoriSettingsHomeIconPalette.ACCOUNT_CONNECTION,
                KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS,
            ),
            KiyoriSettingsHomeEntry(
                "智能体",
                KiyoriActionIcons.aiAssistant,
                KiyoriSettingsHomeIconPalette.AI_ASSISTANT,
                KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT,
                titleRes = R.string.agent_settings_title,
            ),
            KiyoriSettingsHomeEntry(
                "工具箱",
                Icons.Outlined.Apps,
                KiyoriSettingsHomeIconPalette.MINI_APP,
                KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS,
            ),
        ),
        listOf(
            KiyoriSettingsHomeEntry(
                KIYORI_BROWSER_SETTINGS_PAGE_TITLE,
                Icons.Outlined.Language,
                KiyoriSettingsHomeIconPalette.BROWSER,
                KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS,
            ),
            KiyoriSettingsHomeEntry(
                KIYORI_DOWNLOAD_SETTINGS_PAGE_TITLE,
                Icons.Outlined.Download,
                KiyoriSettingsHomeIconPalette.DOWNLOADS,
                KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS,
            ),
            KiyoriSettingsHomeEntry(
                "文件管理器",
                Icons.Outlined.Folder,
                KiyoriSettingsHomeIconPalette.FILE_MANAGER,
                KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS,
            ),
        ),
        listOf(
            KiyoriSettingsHomeEntry(
                KIYORI_PLAYER_SETTINGS_PAGE_TITLE,
                Icons.Outlined.PlayCircle,
                KiyoriSettingsHomeIconPalette.VIDEO_PLAYER,
                KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS,
            ),
            KiyoriSettingsHomeEntry(
                "音乐播放器",
                Icons.Outlined.Audiotrack,
                KiyoriSettingsHomeIconPalette.MUSIC_PLAYER,
                KiyoriSettingsHomeAction.OPEN_MUSIC_SETTINGS,
            ),
            KiyoriSettingsHomeEntry(
                "广告拦截器",
                Icons.Outlined.Shield,
                KiyoriSettingsHomeIconPalette.AD_BLOCKER,
                KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS,
            ),
        ),
        listOf(
            KiyoriSettingsHomeEntry(
                "界面定制",
                Icons.Outlined.Palette,
                KiyoriSettingsHomeIconPalette.APPEARANCE,
                KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS,
            ),
            KiyoriSettingsHomeEntry(
                "数据备份",
                Icons.Outlined.Backup,
                KiyoriSettingsHomeIconPalette.DATA_BACKUP,
                KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS,
            ),
            KiyoriSettingsHomeEntry(
                "更多功能",
                Icons.Outlined.Widgets,
                KiyoriSettingsHomeIconPalette.MORE_FEATURES,
                KiyoriSettingsHomeAction.OPEN_MORE_FEATURES,
            ),
        ),
    )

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
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    BackHandler(enabled = onBack != null) {
        onBack?.invoke()
    }
    KiyoriSettingsTheme {
        val context = LocalContext.current
        val preferencesManager =
            remember(context) { UserPreferencesManager.getInstance(context.applicationContext) }
        val useSystemTheme by preferencesManager.useSystemTheme.collectAsState(initial = false)
        val themeMode by
            preferencesManager.themeMode.collectAsState(
                initial = UserPreferencesManager.THEME_MODE_LIGHT,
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
        val scope = rememberCoroutineScope()
        var showThemeMenu by remember { mutableStateOf(false) }
        var showVersionInfoDialog by remember { mutableStateOf(false) }
        KiyoriCollapsingSettingsPage(
            title = "设置",
            onBack = onBack ?: {},
            navigationIconVisible = onBack != null,
            collapseOnScroll = false,
            headerActionWidth = (KiyoriTopBarGeometry.action * 3).dp,
            headerAction = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KiyoriSettingsHeaderAction(R.drawable.ic_kiyori_settings_header_scan, "扫一扫", KiyoriIconRole.SCANNER, onOpenScanner)
                    com.kiyori.ui.components.KiyoriTopBarIconButton(onClick = { showVersionInfoDialog = true }) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Outlined.Info,
                            contentDescription = "版本信息",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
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
            itemsIndexed(
                items = kiyoriSettingsHomeGroups,
                key = { index, _ -> "settings_home_group_$index" },
                contentType = { _, _ -> "settings_group_card" },
            ) { _, group ->
                KiyoriSettingsHomeGroupCard(
                    entries = group,
                    onOpenAccountConnections = onOpenAccountConnections,
                    onOpenAiAssistant = onOpenAiAssistant,
                    onOpenMiniAppSettings = onOpenMiniAppSettings,
                    onOpenAdBlockSettings = onOpenAdBlockSettings,
                    onOpenBrowserSettings = onOpenBrowserSettings,
                    onOpenDownloadSettings = onOpenDownloadSettings,
                    onOpenPlayerSettings = onOpenPlayerSettings,
                    onOpenMusicSettings = onOpenMusicSettings,
                    onOpenFileManagerSettings = onOpenFileManagerSettings,
                    onOpenAppearanceSettings = onOpenAppearanceSettings,
                    onOpenDataSettings = onOpenDataSettings,
                    onOpenMoreFeatures = onOpenMoreFeatures,
                )
            }
        }
        if (showVersionInfoDialog) {
            val pkgInfo = remember(context) {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            }
            val versionName = pkgInfo?.versionName ?: "0.1.0"
            com.kiyori.ui.components.KiyoriAlertDialog(
                onDismissRequest = { showVersionInfoDialog = false },
                title = { Text("Kiyori 版本信息") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "当前版本：v$versionName（原生 Android 开发版）",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "应用包名：${context.packageName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalKiyoriSettingsColors.current.secondaryText,
                        )
                        Text(
                            text = "当前处于持续开发阶段，不接入第三方远程自动更新或公告推送；如需了解组件许可与合规说明，请前往“更多功能”。",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalKiyoriSettingsColors.current.secondaryText,
                        )
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = { showVersionInfoDialog = false },
                    ) {
                        Text("知道了")
                    }
                },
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
    val shortcutColor = colors.primaryText
    Box {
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
                contentDescription = if (effectiveDarkTheme) "深色主题" else "浅色主题",
                tint = shortcutColor,
                modifier = Modifier.size(KiyoriTopBarGeometry.icon.dp),
            )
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
    val interactionModifier =
        if (onClick == null) {
            Modifier.alpha(0.48f).semantics { disabled() }
        } else {
            Modifier.clickable(role = Role.Button, onClick = onClick)
        }
    Box(
        modifier = Modifier.size(KiyoriTopBarGeometry.action.dp).clip(CircleShape).then(interactionModifier).padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconResId),
            contentDescription = contentDescription,
            tint = LocalKiyoriSettingsColors.current.primaryText,
            modifier = Modifier.size(KiyoriTopBarGeometry.icon.dp),
        )
    }
}

@Composable
private fun KiyoriSettingsHomeGroupCard(
    entries: List<KiyoriSettingsHomeEntry>,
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
) {
    val mistColors = kiyoriMistBackdropColors()
    // 四个分组左上角不显示文字标题，保持纯粹克制的分组玻璃卡片间距
    KiyoriSettingsSection(
        title = null,
    ) {
        entries.forEachIndexed { index, entry ->
            KiyoriSettingsHomeRow(
                entry = entry,
                onOpenAccountConnections = onOpenAccountConnections,
                onOpenAiAssistant = onOpenAiAssistant,
                onOpenMiniAppSettings = onOpenMiniAppSettings,
                onOpenAdBlockSettings = onOpenAdBlockSettings,
                onOpenBrowserSettings = onOpenBrowserSettings,
                onOpenDownloadSettings = onOpenDownloadSettings,
                onOpenPlayerSettings = onOpenPlayerSettings,
                onOpenMusicSettings = onOpenMusicSettings,
                onOpenFileManagerSettings = onOpenFileManagerSettings,
                onOpenAppearanceSettings = onOpenAppearanceSettings,
                onOpenDataSettings = onOpenDataSettings,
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
) {
    val colors = LocalKiyoriSettingsColors.current
    val isInteractive = entry.action != KiyoriSettingsHomeAction.NONE
    val interactionSource = remember { MutableInteractionSource() }
    val distinctIconColors = entry.iconPalette.resolveSettingsHomeIconColors()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .alpha(if (isInteractive) 1f else 0.58f)
                .kiyoriPressScale(interactionSource, enabled = isInteractive)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    enabled = isInteractive,
                ) {
                    when (entry.action) {
                        KiyoriSettingsHomeAction.NONE -> Unit
                        KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS ->
                            onOpenAccountConnections()
                        KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT -> onOpenAiAssistant()
                        KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS -> onOpenBrowserSettings()
                        KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS -> onOpenDownloadSettings()
                        KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS -> onOpenPlayerSettings()
                        KiyoriSettingsHomeAction.OPEN_MUSIC_SETTINGS -> onOpenMusicSettings()
                        KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS -> onOpenFileManagerSettings()
                        KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS -> onOpenMiniAppSettings()
                        KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS -> onOpenAdBlockSettings()
                        KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS ->
                            onOpenAppearanceSettings()
                        KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS -> onOpenDataSettings()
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
        if (isInteractive) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.mutedIcon,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
