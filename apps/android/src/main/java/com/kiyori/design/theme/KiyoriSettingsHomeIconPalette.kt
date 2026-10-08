package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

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
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return resolveKiyoriSettingsHomeIconColors(this, isDark)
}
