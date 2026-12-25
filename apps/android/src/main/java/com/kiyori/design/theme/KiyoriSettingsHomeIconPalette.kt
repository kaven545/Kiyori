package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 工具箱十二种自选颜色的稳定存储标识。
 *
 * 枚举名称作为工具箱已保存颜色 ID 保持兼容；实际颜色统一由功能身份色板解析。
 * 保留已存储颜色的色相含义；设置首页按真实图形解析功能身份。
 */
internal enum class KiyoriSettingsHomeIconPalette {
    ACCOUNT_CONNECTION,
    AI_ASSISTANT,
    MINI_APP,
    BROWSER,
    DOWNLOADS,
    FILE_MANAGER,
    VIDEO_PLAYER,
    MUSIC_PLAYER,
    AD_BLOCKER,
    APPEARANCE,
    DATA_BACKUP,
    MORE_FEATURES,
}

internal fun resolveKiyoriSettingsHomeIconColors(
    palette: KiyoriSettingsHomeIconPalette,
    isDark: Boolean,
): KiyoriSemanticColors =
    resolveKiyoriIconColors(
        when (palette) {
            KiyoriSettingsHomeIconPalette.ACCOUNT_CONNECTION -> KiyoriIconRole.ACCOUNT
            KiyoriSettingsHomeIconPalette.AI_ASSISTANT -> KiyoriIconRole.AI
            KiyoriSettingsHomeIconPalette.MINI_APP -> KiyoriIconRole.DOWNLOAD
            KiyoriSettingsHomeIconPalette.BROWSER -> KiyoriIconRole.BROWSER
            KiyoriSettingsHomeIconPalette.DOWNLOADS -> KiyoriIconRole.TOOLS
            KiyoriSettingsHomeIconPalette.FILE_MANAGER -> KiyoriIconRole.SECURITY
            KiyoriSettingsHomeIconPalette.VIDEO_PLAYER -> KiyoriIconRole.DANGER
            KiyoriSettingsHomeIconPalette.MUSIC_PLAYER -> KiyoriIconRole.FAVORITE
            KiyoriSettingsHomeIconPalette.AD_BLOCKER -> KiyoriIconRole.HISTORY
            KiyoriSettingsHomeIconPalette.APPEARANCE -> KiyoriIconRole.AUDIO
            KiyoriSettingsHomeIconPalette.DATA_BACKUP -> KiyoriIconRole.BACKUP
            KiyoriSettingsHomeIconPalette.MORE_FEATURES -> KiyoriIconRole.NETWORK
        },
        isDark,
    )

@Composable
internal fun KiyoriSettingsHomeIconPalette.resolveSettingsHomeIconColors(): KiyoriSemanticColors {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    return resolveKiyoriSettingsHomeIconColors(this, isDark)
}

/**
 * 设置首页语义图标色板：每个一级设置入口绑定独立功能语义，
 * 避免复用无关模块颜色（例如阅读借用广告拦截、或日志借用红色视频播放器色板）。
 */
internal enum class KiyoriSettingsSectionIconPalette {
    ACCOUNT_CONNECTION,
    AI_ASSISTANT,
    VOICE,
    READING,
    BROWSER,
    FILE_MANAGER,
    DOWNLOADS,
    MUSIC_PLAYER,
    VIDEO_PLAYER,
    MINI_APP,
    APPEARANCE,
    STORAGE_PATHS,
    DATA_BACKUP,
    PERMISSIONS,
    NETWORK_PROXY,
    LOG_CENTER,
    ONBOARDING,
    ABOUT,
    AD_BLOCKER,
    MORE_FEATURES,
}

internal fun KiyoriSettingsHomeIconPalette.toSectionIconPalette(): KiyoriSettingsSectionIconPalette =
    when (this) {
        KiyoriSettingsHomeIconPalette.ACCOUNT_CONNECTION -> KiyoriSettingsSectionIconPalette.ACCOUNT_CONNECTION
        KiyoriSettingsHomeIconPalette.AI_ASSISTANT -> KiyoriSettingsSectionIconPalette.AI_ASSISTANT
        KiyoriSettingsHomeIconPalette.MINI_APP -> KiyoriSettingsSectionIconPalette.MINI_APP
        KiyoriSettingsHomeIconPalette.BROWSER -> KiyoriSettingsSectionIconPalette.BROWSER
        KiyoriSettingsHomeIconPalette.DOWNLOADS -> KiyoriSettingsSectionIconPalette.DOWNLOADS
        KiyoriSettingsHomeIconPalette.FILE_MANAGER -> KiyoriSettingsSectionIconPalette.FILE_MANAGER
        KiyoriSettingsHomeIconPalette.VIDEO_PLAYER -> KiyoriSettingsSectionIconPalette.VIDEO_PLAYER
        KiyoriSettingsHomeIconPalette.MUSIC_PLAYER -> KiyoriSettingsSectionIconPalette.MUSIC_PLAYER
        KiyoriSettingsHomeIconPalette.AD_BLOCKER -> KiyoriSettingsSectionIconPalette.AD_BLOCKER
        KiyoriSettingsHomeIconPalette.APPEARANCE -> KiyoriSettingsSectionIconPalette.APPEARANCE
        KiyoriSettingsHomeIconPalette.DATA_BACKUP -> KiyoriSettingsSectionIconPalette.DATA_BACKUP
        KiyoriSettingsHomeIconPalette.MORE_FEATURES -> KiyoriSettingsSectionIconPalette.MORE_FEATURES
    }

internal fun resolveKiyoriSettingsSectionIconRole(
    palette: KiyoriSettingsSectionIconPalette,
): KiyoriIconRole =
    when (palette) {
        KiyoriSettingsSectionIconPalette.ACCOUNT_CONNECTION -> KiyoriIconRole.ACCOUNT
        KiyoriSettingsSectionIconPalette.AI_ASSISTANT -> KiyoriIconRole.AI
        KiyoriSettingsSectionIconPalette.VOICE -> KiyoriIconRole.AUDIO
        KiyoriSettingsSectionIconPalette.READING -> KiyoriIconRole.READING
        KiyoriSettingsSectionIconPalette.BROWSER -> KiyoriIconRole.BROWSER
        KiyoriSettingsSectionIconPalette.FILE_MANAGER -> KiyoriIconRole.FOLDER
        KiyoriSettingsSectionIconPalette.DOWNLOADS -> KiyoriIconRole.DOWNLOAD
        KiyoriSettingsSectionIconPalette.MUSIC_PLAYER -> KiyoriIconRole.FAVORITE
        KiyoriSettingsSectionIconPalette.VIDEO_PLAYER -> KiyoriIconRole.VIDEO
        KiyoriSettingsSectionIconPalette.MINI_APP -> KiyoriIconRole.TOOLS
        KiyoriSettingsSectionIconPalette.APPEARANCE -> KiyoriIconRole.APPEARANCE
        KiyoriSettingsSectionIconPalette.STORAGE_PATHS -> KiyoriIconRole.STORAGE
        KiyoriSettingsSectionIconPalette.DATA_BACKUP -> KiyoriIconRole.BACKUP
        KiyoriSettingsSectionIconPalette.PERMISSIONS -> KiyoriIconRole.SECURITY
        KiyoriSettingsSectionIconPalette.NETWORK_PROXY -> KiyoriIconRole.NETWORK
        KiyoriSettingsSectionIconPalette.LOG_CENTER -> KiyoriIconRole.CODE
        KiyoriSettingsSectionIconPalette.ONBOARDING -> KiyoriIconRole.LINK
        KiyoriSettingsSectionIconPalette.ABOUT -> KiyoriIconRole.SETTINGS
        KiyoriSettingsSectionIconPalette.AD_BLOCKER -> KiyoriIconRole.HISTORY
        KiyoriSettingsSectionIconPalette.MORE_FEATURES -> KiyoriIconRole.EXTENSION
    }

internal fun resolveKiyoriSettingsSectionIconColors(
    palette: KiyoriSettingsSectionIconPalette,
    isDark: Boolean,
): KiyoriSemanticColors =
    resolveKiyoriIconColors(resolveKiyoriSettingsSectionIconRole(palette), isDark)

@Composable
internal fun KiyoriSettingsSectionIconPalette.resolveSettingsSectionIconColors(): KiyoriSemanticColors {
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    return resolveKiyoriSettingsSectionIconColors(this, isDark)
}
