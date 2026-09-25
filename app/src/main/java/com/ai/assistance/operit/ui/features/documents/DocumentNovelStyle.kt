package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject
import org.json.JSONArray

/**
 * 原版依据：legado-E 8b8de45d7 / defaultData/readConfig.json 首项及 ChapterProvider。
 * 小说字段独立于代码/Markdown 偏好，但仍由 DocumentWorkspace 持久化，避免改变其它格式。
 * lineSpacing 是字体实际高度的十分比，paragraphSpacing 同理；letterSpacing 使用 em。
 */
internal data class DocumentNovelStyle(
    val textSize: Int = 24,
    val lineSpacing: Int = 11,
    val paragraphSpacing: Int = 2,
    val letterSpacing: Int = 0,
    val indent: Int = 2,
    val weight: Int = 0,
    val font: Int = 0,
    val left: Int = 22,
    val right: Int = 22,
    val top: Int = 8,
    val bottom: Int = 8,
    val titleSize: Int = 4,
    val titleTop: Int = 0,
    val titleBottom: Int = 0,
    val titleMode: Int = 0,
    val preset: Int = 0,
    val night: Boolean = false,
    val showInfo: Boolean = true,
    /** Legado 的五种翻页入口；滚动为现有连续阅读的兼容默认值。 */
    val pageAnimation: Int = 3,
    /** 每个预设的日/夜取色可单独覆盖，键为 preset * 2 + night。 */
    val customColors: Map<Int, DocumentPaperColors> = emptyMap(),
    val narrationSkipSilence: Boolean = false,
    val narrationStreaming: Boolean = false,
    val presetNames: Map<Int, String> = emptyMap(),
    val hideStatusBar: Boolean = false,
    val hideNavigationBar: Boolean = false,
    val volumeKeys: Boolean = false,
    val reverseVolumeKeys: Boolean = false,
    val keyboardPaging: Boolean = true,
    val tapZone: Int = 28,
    val reverseTap: Boolean = false,
    val swipeThreshold: Int = 12,
    val selectText: Boolean = true,
    val imageZoom: Boolean = true,
    val bookProgress: Boolean = false,
    val shareLayout: Boolean = true,
    val presetLayouts: Map<Int, DocumentNovelPresetLayout> = emptyMap(),
    val extraPresets: List<DocumentNovelPreset> = emptyList(),
    val chineseMode: Int = 0,
    val fontPath: String = "",
    val info: DocumentNovelInfoStyle = DocumentNovelInfoStyle(),
) {
    fun normalized() = copy(textSize = textSize.coerceIn(12, 50), lineSpacing = lineSpacing.coerceIn(10, 30),
        paragraphSpacing = paragraphSpacing.coerceIn(0, 20), letterSpacing = letterSpacing.coerceIn(-50, 50),
        indent = indent.coerceIn(0, 4), weight = weight.coerceIn(0, 2), font = font.coerceIn(0, 2), chineseMode = chineseMode.coerceIn(0, 2),
        left = left.coerceIn(0, 100), right = right.coerceIn(0, 100), top = top.coerceIn(0, 100), bottom = bottom.coerceIn(0, 100),
        titleSize = titleSize.coerceIn(-4, 20), titleTop = titleTop.coerceIn(0, 100), titleBottom = titleBottom.coerceIn(0, 100),
        titleMode = titleMode.coerceIn(0, 2), preset = preset.coerceIn(0, documentNovelPresets.lastIndex + extraPresets.size.coerceAtMost(26)),
        pageAnimation = pageAnimation.coerceIn(0, 4),
        tapZone = tapZone.coerceIn(15, 40), swipeThreshold = swipeThreshold.coerceIn(5, 30),
        extraPresets = extraPresets.take(26),
        presetLayouts = presetLayouts.filterKeys { it in -1..presets().lastIndex },
        presetNames = presetNames.filterKeys { it in presets().indices }
            .mapValues { it.value.trim().take(24) }.filterValues { it.isNotEmpty() },
        customColors = customColors.filterKeys { it in 0..(presets().lastIndex * 2 + 1) })

    fun json(): JSONObject = JSONObject().put("textSize", textSize).put("lineSpacing", lineSpacing)
        .put("paragraphSpacing", paragraphSpacing).put("letterSpacing", letterSpacing).put("indent", indent)
        .put("weight", weight).put("font", font).put("left", left).put("right", right).put("top", top).put("bottom", bottom)
        .put("titleSize", titleSize).put("titleTop", titleTop).put("titleBottom", titleBottom).put("titleMode", titleMode)
        .put("preset", preset).put("night", night).put("showInfo", showInfo).put("pageAnimation", pageAnimation)
        .put("narrationSkipSilence", narrationSkipSilence).put("narrationStreaming", narrationStreaming)
        .put("hideStatusBar", hideStatusBar).put("hideNavigationBar", hideNavigationBar)
        .put("volumeKeys", volumeKeys).put("reverseVolumeKeys", reverseVolumeKeys).put("keyboardPaging", keyboardPaging)
        .put("tapZone", tapZone).put("reverseTap", reverseTap).put("swipeThreshold", swipeThreshold)
        .put("selectText", selectText).put("imageZoom", imageZoom).put("bookProgress", bookProgress)
        .put("shareLayout", shareLayout)
        .put("chineseMode", chineseMode).put("fontPath", fontPath)
        .put("info", info.json())
        .put("presetLayouts", JSONObject().also { layouts -> presetLayouts.forEach { (key, value) -> layouts.put(key.toString(), value.json()) } })
        .put("extraPresets", JSONArray().also { values -> extraPresets.forEach { values.put(JSONObject(documentNovelPresetJson(it.name, it.day, it.night))) } })
        .put("presetNames", JSONObject().also { names -> presetNames.forEach { (key, value) -> names.put(key.toString(), value) } })
        .put("customColors", JSONObject().also { colors -> customColors.forEach { (key, value) ->
            colors.put(key.toString(), JSONObject().put("background", value.background)
                .put("text", value.text).put("secondary", value.secondary).put("accent", value.accent)
                .put("darkStatusIcons", value.darkStatusIcons))
        } })

    companion object {
        fun fromJson(json: JSONObject?): DocumentNovelStyle {
            if (json == null) return DocumentNovelStyle()
            val overrides = buildMap {
                json.optJSONObject("customColors")?.let { colors -> colors.keys().forEach { name ->
                    val key = name.toIntOrNull() ?: return@forEach
                    val value = colors.optJSONObject(name) ?: return@forEach
                    put(key, DocumentPaperColors(value.optLong("background"), value.optLong("text"), value.optLong("secondary"),
                        if (value.has("accent") && !value.isNull("accent")) value.optLong("accent") else null,
                        if (value.has("darkStatusIcons") && !value.isNull("darkStatusIcons")) value.optBoolean("darkStatusIcons") else null))
                } }
            }
            return DocumentNovelStyle(json.optInt("textSize", 24), json.optInt("lineSpacing", 11),
                json.optInt("paragraphSpacing", 2), json.optInt("letterSpacing", 0), json.optInt("indent", 2),
                json.optInt("weight", 0), json.optInt("font", 0), json.optInt("left", 22), json.optInt("right", 22),
                json.optInt("top", 8), json.optInt("bottom", 8), json.optInt("titleSize", 4),
                json.optInt("titleTop", 0), json.optInt("titleBottom", 0), json.optInt("titleMode", 0),
                json.optInt("preset", 0), json.optBoolean("night", false), json.optBoolean("showInfo", true),
                json.optInt("pageAnimation", 3), overrides,
                json.optBoolean("narrationSkipSilence", false), json.optBoolean("narrationStreaming", false),
                presetNames = buildMap { json.optJSONObject("presetNames")?.let { names ->
                    names.keys().forEach { key -> key.toIntOrNull()?.let { put(it, names.optString(key)) } }
                } },
                hideStatusBar = json.optBoolean("hideStatusBar", false), hideNavigationBar = json.optBoolean("hideNavigationBar", false),
                volumeKeys = json.optBoolean("volumeKeys", false), reverseVolumeKeys = json.optBoolean("reverseVolumeKeys", false),
                keyboardPaging = json.optBoolean("keyboardPaging", true), tapZone = json.optInt("tapZone", 28),
                reverseTap = json.optBoolean("reverseTap", false), swipeThreshold = json.optInt("swipeThreshold", 12),
                selectText = json.optBoolean("selectText", true), imageZoom = json.optBoolean("imageZoom", true),
                bookProgress = json.optBoolean("bookProgress", false),
                shareLayout = json.optBoolean("shareLayout", true),
                chineseMode = json.optInt("chineseMode", 0), fontPath = json.optString("fontPath", ""),
                info = DocumentNovelInfoStyle.fromJson(json.optJSONObject("info")),
                presetLayouts = buildMap { json.optJSONObject("presetLayouts")?.let { layouts ->
                    layouts.keys().forEach { key -> key.toIntOrNull()?.let { index ->
                        layouts.optJSONObject(key)?.let { put(index, DocumentNovelPresetLayout.fromJson(it)) }
                    } }
                } },
                extraPresets = buildList { json.optJSONArray("extraPresets")?.let { values ->
                    for (i in 0 until minOf(values.length(), 26)) add(documentNovelParsePreset(values.getJSONObject(i).toString()))
                } }).normalized()
        }
    }
}

/** 颜色/菜单行为不改变字形几何，不能因此重发字符导航而让正文跳动。 */
internal fun DocumentNovelStyle.layoutEquals(other: DocumentNovelStyle): Boolean =
    textSize == other.textSize && lineSpacing == other.lineSpacing && paragraphSpacing == other.paragraphSpacing &&
        letterSpacing == other.letterSpacing && indent == other.indent && weight == other.weight && font == other.font &&
        chineseMode == other.chineseMode && fontPath == other.fontPath && info.copy(color = null, dividerColor = null) == other.info.copy(color = null, dividerColor = null) &&
        left == other.left && right == other.right && top == other.top && bottom == other.bottom &&
        titleSize == other.titleSize && titleTop == other.titleTop && titleBottom == other.titleBottom && titleMode == other.titleMode

internal fun DocumentNovelStyle.presets(): List<DocumentNovelPreset> = documentNovelPresets + extraPresets
internal fun DocumentNovelStyle.presetName(index: Int = preset): String = presetNames[index] ?: presets()[index].name

internal data class DocumentNovelPreset(val name: String, val day: DocumentPaperColors, val night: DocumentPaperColors)
internal val documentNovelPresets = listOf(
    DocumentNovelPreset("微信读书", DocumentPaperColors(0xFFC0EDC6, 0xFF0B0B0B, 0xFF606060), DocumentPaperColors(0xFF000000, 0xFFADADAD, 0xFF909090)),
    DocumentNovelPreset("预设1", DocumentPaperColors(0xFFFFFFFF, 0xFF000000, 0xFF606060), DocumentPaperColors(0xFF000000, 0xFFFFFFFF, 0xFFADADAD)),
    DocumentNovelPreset("预设2", DocumentPaperColors(0xFFDDC090, 0xFF3E3422, 0xFF66573F), DocumentPaperColors(0xFF3C3F43, 0xFFDCDFE1, 0xFFA0A0A0)),
    DocumentNovelPreset("预设3", DocumentPaperColors(0xFFC2D8AA, 0xFF596C44, 0xFF596C44), DocumentPaperColors(0xFF3C3F43, 0xFF88C16F, 0xFF88C16F)),
    DocumentNovelPreset("预设4", DocumentPaperColors(0xFFDBB8E2, 0xFF68516C, 0xFF68516C), DocumentPaperColors(0xFF3C3F43, 0xFFF6AEAE, 0xFFF6AEAE)),
    DocumentNovelPreset("预设5", DocumentPaperColors(0xFFABCEE0, 0xFF3D4C54, 0xFF3D4C54), DocumentPaperColors(0xFF3C3F43, 0xFF90BFF5, 0xFF90BFF5)),
)

internal fun DocumentNovelStyle.colors(): DocumentPaperColors = customColors[preset * 2 + if (night) 1 else 0]
    ?: presets()[preset].let { if (night) it.night else it.day }
