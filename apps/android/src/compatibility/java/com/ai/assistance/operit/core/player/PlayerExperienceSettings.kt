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
