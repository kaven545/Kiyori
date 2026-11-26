package com.ai.assistance.operit.core.player

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import org.json.JSONObject

/** 字幕与音频参数沿原 settings/config 通道传递，UI 不直接访问 mpv。 */
@Parcelize
internal data class PlayerSubtitleStyle(
    val position: Int = 95,
    val textColor: String = "#FFFFFFFF",
    val borderSize: Int = 2,
    val bold: Boolean = false,
    val background: Boolean = false,
    val overrideAss: Boolean = false,
    val preferChinese: Boolean = true,
    val autoLoad: Boolean = true,
    val font: String = "Noto Sans CJK SC",
) : Parcelable {
    init {
        require(position in 0..100 && borderSize in 0..5)
        require(textColor in PLAYER_SUBTITLE_COLORS)
        require(font in PLAYER_SUBTITLE_FONTS)
    }
}

internal val PLAYER_SUBTITLE_COLORS = listOf("#FFFFFFFF", "#FFFFE082", "#FF80DEEA", "#FFA5D6A7")
internal val PLAYER_SUBTITLE_FONTS = listOf("Noto Sans CJK SC", "sans-serif", "serif", "monospace")

@Parcelize
internal data class PlayerAudioOptions(
    val channels: String = "auto-safe",
    val normalize: Boolean = false,
) : Parcelable {
    init { require(channels in listOf("auto-safe", "stereo", "mono")) }
}

internal data class PlayerDanmakuSettings(
    val enabled: Boolean = true,
    val opacity: Int = 85,
    val textSize: Int = 22,
    val areaPercent: Int = 50,
    val durationSeconds: Int = 8,
    val showScroll: Boolean = true,
    val showTop: Boolean = true,
    val showBottom: Boolean = true,
    val deduplicate: Boolean = true,
    val blockedWords: String = "",
    val server: String = "",
    val chConvert: Int = 0,
    val lineSpacingPercent: Int = 40,
    val fontWeight: Int = 700,
    val borderSize: Int = 1,
    val showColor: Boolean = true,
    val massive: Boolean = false,
    val followSpeed: Boolean = true,
    val sourceBilibili: Boolean = true,
    val sourceGamer: Boolean = true,
    val sourceDandan: Boolean = true,
) {
    init {
        require(opacity in 10..100 && textSize in 10..48 && areaPercent in 0..100 && durationSeconds in 2..16)
        require(blockedWords.length <= 4000 && server.length <= 2048)
        require(chConvert in 0..2 && lineSpacingPercent in 0..200)
        require(fontWeight in 100..900 && fontWeight % 100 == 0 && borderSize in 0..5)
    }
}

internal data class PlayerControlSettings(
    val showClock: Boolean = true,
    val showBattery: Boolean = true,
    val showNetworkSpeed: Boolean = true,
    val persistentProgress: Boolean = false,
    val buttonBackground: Boolean = true,
    val autoHideSeconds: Int = 4,
    val introSeconds: Int = 0,
    val outroSeconds: Int = 0,
) {
    init { require(autoHideSeconds in 2..10 && introSeconds in 0..300 && outroSeconds in 0..300) }
}

internal fun PlayerSubtitleStyle.toJson() = JSONObject().put("position", position).put("color", textColor)
    .put("border", borderSize).put("bold", bold).put("background", background)
    .put("overrideAss", overrideAss).put("preferChinese", preferChinese).put("autoLoad", autoLoad).put("font", font).toString()
internal fun readPlayerSubtitleStyle(raw: String): PlayerSubtitleStyle = JSONObject(raw).let {
    PlayerSubtitleStyle(it.optInt("position", 95), it.optString("color", "#FFFFFFFF"), it.optInt("border", 2),
        it.optBoolean("bold"), it.optBoolean("background"), it.optBoolean("overrideAss"), it.optBoolean("preferChinese", true),
        it.optBoolean("autoLoad", true), it.optString("font", "Noto Sans CJK SC"))
}
internal fun PlayerAudioOptions.toJson() = JSONObject().put("channels", channels).put("normalize", normalize).toString()
internal fun readPlayerAudioOptions(raw: String): PlayerAudioOptions = JSONObject(raw).let {
    PlayerAudioOptions(it.optString("channels", "auto-safe"), it.optBoolean("normalize"))
}
internal fun PlayerDanmakuSettings.toJson() = JSONObject().put("enabled", enabled).put("opacity", opacity)
    .put("textSize", textSize).put("area", areaPercent).put("duration", durationSeconds)
    .put("scroll", showScroll).put("top", showTop).put("bottom", showBottom).put("deduplicate", deduplicate)
    .put("blocked", blockedWords).put("server", server).put("chConvert",chConvert).put("lineSpacing",lineSpacingPercent)
    .put("fontWeight",fontWeight).put("borderSize",borderSize).put("color",showColor).put("massive",massive)
    .put("followSpeed",followSpeed).put("sourceBilibili",sourceBilibili).put("sourceGamer",sourceGamer).put("sourceDandan",sourceDandan).toString()
internal fun readPlayerDanmakuSettings(raw: String): PlayerDanmakuSettings = JSONObject(raw).let {
    PlayerDanmakuSettings(it.optBoolean("enabled", true), it.optInt("opacity", 85), it.optInt("textSize", 22),
        it.optInt("area", 50), it.optInt("duration", 8), it.optBoolean("scroll", true), it.optBoolean("top", true),
        it.optBoolean("bottom", true), it.optBoolean("deduplicate", true), it.optString("blocked"), it.optString("server"),
        it.optInt("chConvert",0),it.optInt("lineSpacing",40),it.optInt("fontWeight",700),it.optInt("borderSize",1),
        it.optBoolean("color",true),it.optBoolean("massive"),it.optBoolean("followSpeed",true),
        it.optBoolean("sourceBilibili",true),it.optBoolean("sourceGamer",true),it.optBoolean("sourceDandan",true))
}
internal fun PlayerControlSettings.toJson() = JSONObject().put("clock", showClock).put("battery", showBattery)
    .put("network", showNetworkSpeed).put("progress", persistentProgress).put("background", buttonBackground)
    .put("hide", autoHideSeconds).put("intro", introSeconds).put("outro", outroSeconds).toString()
internal fun readPlayerControlSettings(raw: String): PlayerControlSettings = JSONObject(raw).let {
    PlayerControlSettings(it.optBoolean("clock", true), it.optBoolean("battery", true), it.optBoolean("network", true),
        it.optBoolean("progress"), it.optBoolean("background", true), it.optInt("hide", 4), it.optInt("intro"), it.optInt("outro"))
}

internal enum class PlayerFrameInterpolationMode(
    val persistedId: String,
    val nativeId: Int,
    val shortLabel: String,
    val displayName: String,
    val description: String,
) {
    OFF(
        persistedId = "off",
        nativeId = 0,
        shortLabel = "关",
        displayName = "关闭",
        description = "原始帧率直通，不启用 GPU 光流插帧",
    ),
    ULTRA(
        persistedId = "ultra",
        nativeId = 1,
        shortLabel = "极致",
        displayName = "极致光流 (2×)",
        description = "5 层金字塔双向光流 + 720p 分析 + 3 轮 DIS 亚像素精修，专为骁龙 8 系旗舰优化",
    ),
    BALANCED(
        persistedId = "balanced",
        nativeId = 2,
        shortLabel = "均衡",
        displayName = "均衡光流 (2×)",
        description = "4 层金字塔双向光流 + 540p 分析，低功耗且与 Anime4K A+ 轻松并行",
    ),
    ANIME(
        persistedId = "anime",
        nativeId = 3,
        shortLabel = "动画",
        displayName = "动画专精 (2×)",
        description = "针对一拍二/一拍三重复帧自动跳过、强切镜抑制与线条/字幕零形变优化",
    ),
    CINEMA(
        persistedId = "cinema",
        nativeId = 4,
        shortLabel = "电影",
        displayName = "电影自然 (2×)",
        description = "柔和遮挡重建与加强伪影抑制，消除 24fps 抖动同时保持自然电影感",
    ),
    ;

    val enabled: Boolean
        get() = this != OFF

    companion object {
        fun fromPersistedId(value: String): PlayerFrameInterpolationMode =
            entries.singleOrNull { it.persistedId == value }
                ?: throw IllegalArgumentException("Unsupported frame interpolation mode: $value")
    }
}

internal enum class PlayerFrameInterpolationArtifactMasking(
    val persistedId: String,
    val nativeId: Int,
    val displayName: String,
    val description: String,
) {
    OFF("off", 0, "关闭", "完全保留光流位移，适合规则慢速运镜"),
    WEAK("weak", 1, "轻度", "轻微抑制极端遮挡撕裂，保留最大顺滑感"),
    MEDIUM("medium", 2, "标准", "SVP 风格均衡遮挡与伪影抑制（推荐）"),
    STRONG("strong", 3, "强力", "优先画面纯净，复杂粒子与高速动作自动柔和过渡"),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerFrameInterpolationArtifactMasking =
            entries.singleOrNull { it.persistedId == value }
                ?: throw IllegalArgumentException("Unsupported artifact masking: $value")
    }
}

internal enum class PlayerFrameInterpolationSceneChange(
    val persistedId: String,
    val nativeId: Int,
    val displayName: String,
    val description: String,
) {
    REPEAT_CLEAN("repeat_clean", 0, "自动抑制（推荐）", "GPU 实时检测硬切镜头，切镜瞬间输出原帧零果冻"),
    SOFT_BLEND("soft_blend", 1, "柔和过渡", "切镜瞬间采用轻量淡入淡出过渡"),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerFrameInterpolationSceneChange =
            entries.singleOrNull { it.persistedId == value }
                ?: throw IllegalArgumentException("Unsupported scene change mode: $value")
    }
}

internal val PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS = listOf(60, 90, 120)

@Parcelize
internal data class PlayerFrameInterpolationSettings(
    val mode: PlayerFrameInterpolationMode = PlayerFrameInterpolationMode.OFF,
    val artifactMasking: PlayerFrameInterpolationArtifactMasking =
        PlayerFrameInterpolationArtifactMasking.MEDIUM,
    val sceneChangeMode: PlayerFrameInterpolationSceneChange =
        PlayerFrameInterpolationSceneChange.REPEAT_CLEAN,
    val maxOutputFps: Int = 120,
    val subtitleGuard: Boolean = true,
    val showFpsHud: Boolean = false,
) : Parcelable {
    val enabled: Boolean
        get() = mode.enabled

    init {
        require(maxOutputFps in PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS) {
            "Unsupported frame interpolation max output FPS: $maxOutputFps"
        }
    }
}

@Parcelize
internal data class PlayerFrameInterpolationTelemetry(
    val active: Boolean = false,
    val sourceFps: Float = 0f,
    val outputFps: Float = 0f,
    val gpuTimeMs: Float = 0f,
    val interpolatedFrames: Long = 0L,
    val sceneCuts: Long = 0L,
    val duplicateSkips: Long = 0L,
    val bypassReasonId: String = "none",
) : Parcelable {
    fun bypassReasonLabel(): String? =
        when (bypassReasonId) {
            "paused" -> "已暂停待机"
            "fps_cap" -> "片源帧率已达上限，自动直通"
            "high_speed" -> "高倍速播放中，自动直通"
            "warmup" -> "正在建立光流帧缓冲"
            "unsupported" -> "当前环境不支持 ES 3.1+ 计算着色器，已回退直通"
            else -> null
        }
}

internal fun PlayerFrameInterpolationSettings.toJson(): String =
    JSONObject()
        .put("mode", mode.persistedId)
        .put("artifactMasking", artifactMasking.persistedId)
        .put("sceneChangeMode", sceneChangeMode.persistedId)
        .put("maxOutputFps", maxOutputFps)
        .put("subtitleGuard", subtitleGuard)
        .put("showFpsHud", showFpsHud)
        .toString()

internal fun readPlayerFrameInterpolationSettings(raw: String): PlayerFrameInterpolationSettings =
    JSONObject(raw).let { json ->
        val maxFps = json.optInt("maxOutputFps", 120)
        PlayerFrameInterpolationSettings(
            mode =
                PlayerFrameInterpolationMode.entries.singleOrNull {
                    it.persistedId == json.optString("mode", PlayerFrameInterpolationMode.OFF.persistedId)
                } ?: PlayerFrameInterpolationMode.OFF,
            artifactMasking =
                PlayerFrameInterpolationArtifactMasking.entries.singleOrNull {
                    it.persistedId ==
                        json.optString(
                            "artifactMasking",
                            PlayerFrameInterpolationArtifactMasking.MEDIUM.persistedId,
                        )
                } ?: PlayerFrameInterpolationArtifactMasking.MEDIUM,
            sceneChangeMode =
                PlayerFrameInterpolationSceneChange.entries.singleOrNull {
                    it.persistedId ==
                        json.optString(
                            "sceneChangeMode",
                            PlayerFrameInterpolationSceneChange.REPEAT_CLEAN.persistedId,
                        )
                } ?: PlayerFrameInterpolationSceneChange.REPEAT_CLEAN,
            maxOutputFps =
                if (maxFps in PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS) maxFps else 120,
            subtitleGuard = json.optBoolean("subtitleGuard", true),
            showFpsHud = json.optBoolean("showFpsHud", false),
        )
    }
