package com.kiyori.feature.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FilterHdr
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.LocalMovies
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationArtifactMasking
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMultiplier
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSceneChange
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.ai.assistance.operit.core.player.PlayerVideoColorPreset
import com.ai.assistance.operit.core.player.PlayerVideoColorSettings
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.runtime.player.Anime4KMode
import com.kiyori.runtime.player.PlayerDecoderBackend
import com.kiyori.runtime.player.PlayerSettings

internal enum class PlayerVisualPresetCategory(val label: String) {
    ALL("全部"),
    ANIME("番剧"),
    CINEMA("电影"),
    GENERAL("通用"),
}

/**
 * 视频播放器场景画质预设唯一目录：由「设置 → 视频播放器」与播放内快捷面板共享。
 * 每个预设协同配置超分、GPU 光流插帧与画面色彩，避免零散组合造成伪影或功耗浪费。
 */
internal enum class PlayerVisualPreset(
    val title: String,
    val shortTitle: String,
    val specTag: String,
    val description: String,
    val category: PlayerVisualPresetCategory,
    val icon: ImageVector,
    val tone: KiyoriSemanticTone,
    val preferredDecoder: PlayerDecoderBackend?,
    val anime4KMode: Anime4KMode,
    val rememberAnime4K: Boolean,
    val vfiMode: PlayerFrameInterpolationMode,
    val rememberVfi: Boolean,
    val vfiMultiplier: PlayerFrameInterpolationMultiplier,
    val vfiMasking: PlayerFrameInterpolationArtifactMasking,
    val vfiMaxFpsOverride: Int? = null,
    val colorPreset: PlayerVideoColorPreset,
) {
    ANIME_MASTER(
        title = "番剧 · 旗舰超清",
        shortTitle = "番剧超清",
        specTag = "动漫旗舰 · 满帧 · 鲜明",
        description = "适用于高清 1080p 与 BD 番剧；双阶段 CNN 线条重建搭配动漫专精光流与鲜明通透色彩。",
        category = PlayerVisualPresetCategory.ANIME,
        icon = Icons.Outlined.AutoAwesome,
        tone = KiyoriSemanticTone.PURPLE,
        preferredDecoder = PlayerDecoderBackend.MEDIACODEC_COPY,
        anime4KMode = Anime4KMode.ANIME_ULTRA,
        rememberAnime4K = true,
        vfiMode = PlayerFrameInterpolationMode.ANIME,
        rememberVfi = true,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
        colorPreset = PlayerVideoColorPreset.ANIME_VIVID,
    ),
    ANIME_STREAMING(
        title = "番剧 · 在线纯净",
        shortTitle = "在线纯净",
        specTag = "降噪超分 · 强力护帧",
        description = "专为在线流媒体与低码率番剧调校；去色带降噪并强力抑制复杂粒子与高速打斗伪影。",
        category = PlayerVisualPresetCategory.ANIME,
        icon = Icons.Outlined.Tv,
        tone = KiyoriSemanticTone.CYAN,
        preferredDecoder = PlayerDecoderBackend.MEDIACODEC_COPY,
        anime4KMode = Anime4KMode.ANIME_DENOISE_ULTRA,
        rememberAnime4K = true,
        vfiMode = PlayerFrameInterpolationMode.ANIME,
        rememberVfi = true,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.STRONG,
        colorPreset = PlayerVideoColorPreset.STANDARD,
    ),
    ANIME_LIGHT(
        title = "番剧 · 轻盈追番",
        shortTitle = "轻盈追番",
        specTag = "柔和重建 · 2× 60fps",
        description = "均衡低热追番方案；保留手绘线条清晰度与 2× 轻量补帧，长时间连看更省电。",
        category = PlayerVisualPresetCategory.ANIME,
        icon = Icons.Outlined.Bolt,
        tone = KiyoriSemanticTone.BLUE,
        preferredDecoder = PlayerDecoderBackend.MEDIACODEC_COPY,
        anime4KMode = Anime4KMode.B,
        rememberAnime4K = true,
        vfiMode = PlayerFrameInterpolationMode.BALANCED,
        rememberVfi = true,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.X2,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
        vfiMaxFpsOverride = 60,
        colorPreset = PlayerVideoColorPreset.STANDARD,
    ),
    CINEMA_THEATER(
        title = "电影 · 院线质感",
        shortTitle = "院线质感",
        specTag = "SSim 重建 · 影院深邃",
        description = "高码率蓝光电影与纪录片首选；保留胶片颗粒与自然肤色，消除 24fps 镜头顿挫。",
        category = PlayerVisualPresetCategory.CINEMA,
        icon = Icons.Outlined.LocalMovies,
        tone = KiyoriSemanticTone.ORANGE,
        preferredDecoder = PlayerDecoderBackend.MEDIACODEC_COPY,
        anime4KMode = Anime4KMode.REAL_CINEMA,
        rememberAnime4K = true,
        vfiMode = PlayerFrameInterpolationMode.CINEMA,
        rememberVfi = true,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
        colorPreset = PlayerVideoColorPreset.CINEMA_DEEP,
    ),
    CINEMA_REAL_HD(
        title = "影视 · 写实高清",
        shortTitle = "写实高清",
        specTag = "FSR 锐化 · 电影光流",
        description = "真人剧集、综艺、实拍与游戏录屏推荐；方向自适应超分零油画感，主体边缘更立体。",
        category = PlayerVisualPresetCategory.CINEMA,
        icon = Icons.Outlined.HighQuality,
        tone = KiyoriSemanticTone.GREEN,
        preferredDecoder = PlayerDecoderBackend.MEDIACODEC_COPY,
        anime4KMode = Anime4KMode.REAL_FSR,
        rememberAnime4K = true,
        vfiMode = PlayerFrameInterpolationMode.CINEMA,
        rememberVfi = true,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
        colorPreset = PlayerVideoColorPreset.STANDARD,
    ),
    MASTER_4K_SHARP(
        title = "原盘 · 4K 锐利",
        shortTitle = "4K 锐利",
        specTag = "CAS 轻锐 · 原生帧率",
        description = "适合 4K HDR 或 60fps 高码率原盘；保持原味帧率不插帧，极低 GPU 开销微调通透度。",
        category = PlayerVisualPresetCategory.CINEMA,
        icon = Icons.Outlined.FilterHdr,
        tone = KiyoriSemanticTone.PINK,
        preferredDecoder = PlayerDecoderBackend.MEDIACODEC_COPY,
        anime4KMode = Anime4KMode.SHARP_CAS,
        rememberAnime4K = true,
        vfiMode = PlayerFrameInterpolationMode.OFF,
        rememberVfi = false,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
        colorPreset = PlayerVideoColorPreset.STANDARD,
    ),
    NIGHT_EYE_CARE(
        title = "夜间 · 柔和护眼",
        shortTitle = "夜间护眼",
        specTag = "CAS 轻锐 · 柔和护眼",
        description = "熄灯或睡前观影推荐；适度柔和刺眼高光与对比度，减少长时间观看的视觉疲劳。",
        category = PlayerVisualPresetCategory.GENERAL,
        icon = Icons.Outlined.Bedtime,
        tone = KiyoriSemanticTone.BLUE,
        preferredDecoder = PlayerDecoderBackend.MEDIACODEC_COPY,
        anime4KMode = Anime4KMode.SHARP_CAS,
        rememberAnime4K = true,
        vfiMode = PlayerFrameInterpolationMode.OFF,
        rememberVfi = false,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
        colorPreset = PlayerVideoColorPreset.EYE_CARE,
    ),
    ORIGINAL_POWER_SAVE(
        title = "原画 · 极速省电",
        shortTitle = "原画省电",
        specTag = "关闭增强 · 原帧直通",
        description = "关闭全部超分与插帧着色器并恢复标准原色；最低发热与电量消耗，适合低电量或离线长看。",
        category = PlayerVisualPresetCategory.GENERAL,
        icon = Icons.Outlined.BatterySaver,
        tone = KiyoriSemanticTone.GREEN,
        preferredDecoder = null,
        anime4KMode = Anime4KMode.OFF,
        rememberAnime4K = false,
        vfiMode = PlayerFrameInterpolationMode.OFF,
        rememberVfi = false,
        vfiMultiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
        vfiMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
        colorPreset = PlayerVideoColorPreset.STANDARD,
    ),
    ;

    fun buildFrameInterpolation(
        base: PlayerFrameInterpolationSettings,
        recommendedFpsCap: Int,
    ): PlayerFrameInterpolationSettings =
        if (!vfiMode.enabled) {
            base.copy(mode = PlayerFrameInterpolationMode.OFF)
        } else {
            base.copy(
                mode = vfiMode,
                multiplier = vfiMultiplier,
                artifactMasking = vfiMasking,
                sceneChangeMode = PlayerFrameInterpolationSceneChange.REPEAT_CLEAN,
                maxOutputFps = vfiMaxFpsOverride ?: recommendedFpsCap,
                subtitleGuard = true,
            )
        }

    fun matchesSettings(settings: PlayerSettings): Boolean {
        val srMatches =
            if (rememberAnime4K) {
                settings.rememberAnime4KMode && settings.anime4KMode == anime4KMode
            } else {
                !settings.rememberAnime4KMode || settings.anime4KMode == Anime4KMode.OFF
            }
        val vfiMatches =
            if (rememberVfi) {
                settings.rememberFrameInterpolation &&
                    settings.frameInterpolation.mode == vfiMode &&
                    settings.frameInterpolation.multiplier == vfiMultiplier &&
                    settings.frameInterpolation.artifactMasking == vfiMasking &&
                    (vfiMaxFpsOverride == null || settings.frameInterpolation.maxOutputFps == vfiMaxFpsOverride)
            } else {
                !settings.rememberFrameInterpolation || !settings.frameInterpolation.enabled
            }
        val colorMatches = settings.videoColor == colorPreset.settings
        return srMatches && vfiMatches && colorMatches
    }

    fun matchesLiveState(
        anime4KMode: Anime4KMode,
        frameInterpolation: PlayerFrameInterpolationSettings,
        videoColor: PlayerVideoColorSettings,
    ): Boolean {
        val srMatches = anime4KMode == this.anime4KMode
        val vfiMatches =
            if (vfiMode.enabled) {
                frameInterpolation.mode == vfiMode &&
                    frameInterpolation.multiplier == vfiMultiplier &&
                    frameInterpolation.artifactMasking == vfiMasking &&
                    (vfiMaxFpsOverride == null || frameInterpolation.maxOutputFps == vfiMaxFpsOverride)
            } else {
                !frameInterpolation.enabled
            }
        return srMatches && vfiMatches && videoColor == colorPreset.settings
    }

    companion object {
        fun forCategory(category: PlayerVisualPresetCategory): List<PlayerVisualPreset> =
            if (category == PlayerVisualPresetCategory.ALL) entries
            else entries.filter { it.category == category }

        fun findMatchingSettings(settings: PlayerSettings): PlayerVisualPreset? =
            entries.firstOrNull { it.matchesSettings(settings) }

        fun findMatchingLiveState(
            anime4KMode: Anime4KMode,
            frameInterpolation: PlayerFrameInterpolationSettings,
            videoColor: PlayerVideoColorSettings,
        ): PlayerVisualPreset? =
            entries.firstOrNull { it.matchesLiveState(anime4KMode, frameInterpolation, videoColor) }
    }
}
