package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 工具箱 / 文件首页 / 负一屏十二种自选颜色的稳定存储标识。
 *
 * 枚举名称作为已保存颜色 ID 保持向后兼容；实际色值统一由感知均匀的 OKLCH 12 色标准色环解析，
 * 确保每一个色名（绿色/紫色/青绿/蓝色/橙色/橄榄绿/红色/金色/棕色/粉色/靛蓝/青色）与渲染颜色 100% 名实相符。
 */
internal enum class KiyoriSettingsHomeIconPalette(
    val labelZh: String,
    val lightIcon: Color,
    val lightContainer: Color,
    val darkIcon: Color,
    val darkContainer: Color,
) {
    ACCOUNT_CONNECTION("绿色", Color(0xFF2B9348), Color(0xFFECF6EF), Color(0xFF7BD894), Color(0xFF233729)),
    AI_ASSISTANT("紫色", Color(0xFF764CD6), Color(0xFFF1EBFE), Color(0xFFC3A6FF), Color(0xFF312844)),
    MINI_APP("青绿", Color(0xFF0D9278), Color(0xFFE9F6F3), Color(0xFF62D8BE), Color(0xFF213732)),
    BROWSER("蓝色", Color(0xFF257EE6), Color(0xFFEBF3FD), Color(0xFF7BB7FF), Color(0xFF253242)),
    DOWNLOADS("橙色", Color(0xFFD46822), Color(0xFFFDF2EA), Color(0xFFFFB072), Color(0xFF3F2E21)),
    FILE_MANAGER("橄榄绿", Color(0xFF6A8325), Color(0xFFF3F6EA), Color(0xFFBBD46E), Color(0xFF313723)),
    VIDEO_PLAYER("红色", Color(0xFFDC4855), Color(0xFFFDEFF0), Color(0xFFFF8E98), Color(0xFF3E292B)),
    MUSIC_PLAYER("金色", Color(0xFFB58208), Color(0xFFFAF4E6), Color(0xFFF5CA5C), Color(0xFF3C331E)),
    AD_BLOCKER("棕色", Color(0xFF8E6244), Color(0xFFF6F0EC), Color(0xFFD6A989), Color(0xFF382D26)),
    APPEARANCE("粉色", Color(0xFFD64A8A), Color(0xFFFCEFF5), Color(0xFFFF96C7), Color(0xFF3E2934)),
    DATA_BACKUP("靛蓝", Color(0xFF5663DC), Color(0xFFEFF1FD), Color(0xFFA3ADFF), Color(0xFF2B2E40)),
    MORE_FEATURES("青色", Color(0xFF0E8BB5), Color(0xFFE9F5F9), Color(0xFF6AD3F0), Color(0xFF21353C)),
}

internal fun resolveKiyoriSettingsHomeIconColors(
    palette: KiyoriSettingsHomeIconPalette,
    isDark: Boolean,
): KiyoriSemanticColors =
    if (isDark) {
        KiyoriSemanticColors(palette.darkIcon, palette.darkContainer)
    } else {
        KiyoriSemanticColors(
            icon = palette.lightIcon,
            container = palette.lightContainer,
            content = androidx.compose.ui.graphics.lerp(palette.lightIcon, Color.Black, 0.24f),
        )
    }

/** 工具箱 / 文件首页 / 负一屏共用的 12 色中文标签真源。 */
internal val kiyoriCustomIconColorLabels: Map<KiyoriSettingsHomeIconPalette, String> =
    KiyoriSettingsHomeIconPalette.entries.associateWith { it.labelZh }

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
        KiyoriSettingsSectionIconPalette.VOICE -> KiyoriIconRole.VOICE
        KiyoriSettingsSectionIconPalette.READING -> KiyoriIconRole.READING
        KiyoriSettingsSectionIconPalette.BROWSER -> KiyoriIconRole.BROWSER
        KiyoriSettingsSectionIconPalette.FILE_MANAGER -> KiyoriIconRole.FOLDER
        KiyoriSettingsSectionIconPalette.DOWNLOADS -> KiyoriIconRole.DOWNLOAD
        KiyoriSettingsSectionIconPalette.MUSIC_PLAYER -> KiyoriIconRole.AUDIO
        KiyoriSettingsSectionIconPalette.VIDEO_PLAYER -> KiyoriIconRole.VIDEO
        KiyoriSettingsSectionIconPalette.MINI_APP -> KiyoriIconRole.TOOLS
        KiyoriSettingsSectionIconPalette.APPEARANCE -> KiyoriIconRole.APPEARANCE
        KiyoriSettingsSectionIconPalette.STORAGE_PATHS -> KiyoriIconRole.STORAGE
        KiyoriSettingsSectionIconPalette.DATA_BACKUP -> KiyoriIconRole.BACKUP
        KiyoriSettingsSectionIconPalette.PERMISSIONS -> KiyoriIconRole.SECURITY
        KiyoriSettingsSectionIconPalette.NETWORK_PROXY -> KiyoriIconRole.NETWORK
        KiyoriSettingsSectionIconPalette.LOG_CENTER -> KiyoriIconRole.DIAGNOSTICS
        KiyoriSettingsSectionIconPalette.ONBOARDING -> KiyoriIconRole.ONBOARDING
        KiyoriSettingsSectionIconPalette.ABOUT -> KiyoriIconRole.ABOUT
        KiyoriSettingsSectionIconPalette.AD_BLOCKER -> KiyoriIconRole.AD_BLOCK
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
