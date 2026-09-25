package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject

/** 预设仅保存排版字段，不复制 Workspace、阅读位置或整套用户偏好。-1 是共享排版槽。 */
internal data class DocumentNovelPresetLayout(val values: Map<String, Int>, val fontPath: String = "",
    val info: DocumentNovelInfoStyle = DocumentNovelInfoStyle()) {
    fun applyTo(style: DocumentNovelStyle): DocumentNovelStyle = style.copy(
        textSize = values["textSize"] ?: style.textSize, lineSpacing = values["lineSpacing"] ?: style.lineSpacing,
        paragraphSpacing = values["paragraphSpacing"] ?: style.paragraphSpacing,
        letterSpacing = values["letterSpacing"] ?: style.letterSpacing, indent = values["indent"] ?: style.indent,
        weight = values["weight"] ?: style.weight, font = values["font"] ?: style.font,
        left = values["left"] ?: style.left, right = values["right"] ?: style.right,
        top = values["top"] ?: style.top, bottom = values["bottom"] ?: style.bottom,
        titleSize = values["titleSize"] ?: style.titleSize, titleTop = values["titleTop"] ?: style.titleTop,
        titleBottom = values["titleBottom"] ?: style.titleBottom, titleMode = values["titleMode"] ?: style.titleMode,
        pageAnimation = values["pageAnimation"] ?: style.pageAnimation, fontPath = fontPath, info = info)

    fun json() = JSONObject(values).put("fontPath", fontPath).put("info", info.json())

    companion object {
        private val keys = setOf("textSize", "lineSpacing", "paragraphSpacing", "letterSpacing", "indent", "weight", "font",
            "left", "right", "top", "bottom", "titleSize", "titleTop", "titleBottom", "titleMode", "pageAnimation")
        fun fromJson(json: JSONObject) = DocumentNovelPresetLayout(keys.filter { json.has(it) }.associateWith { json.getInt(it) }, json.optString("fontPath", ""),
            DocumentNovelInfoStyle.fromJson(json.optJSONObject("info")))
        fun capture(style: DocumentNovelStyle) = DocumentNovelPresetLayout(mapOf(
            "textSize" to style.textSize, "lineSpacing" to style.lineSpacing, "paragraphSpacing" to style.paragraphSpacing,
            "letterSpacing" to style.letterSpacing, "indent" to style.indent, "weight" to style.weight, "font" to style.font,
            "left" to style.left, "right" to style.right, "top" to style.top, "bottom" to style.bottom,
            "titleSize" to style.titleSize, "titleTop" to style.titleTop, "titleBottom" to style.titleBottom,
            "titleMode" to style.titleMode, "pageAnimation" to style.pageAnimation), style.fontPath, style.info)
    }
}

internal fun DocumentNovelStyle.selectPreset(index: Int): DocumentNovelStyle {
    require(index in presets().indices)
    if (index == preset) return this
    if (shareLayout) return copy(preset = index)
    val saved = presetLayouts + (preset to DocumentNovelPresetLayout.capture(this))
    return (saved[index] ?: DocumentNovelPresetLayout.capture(DocumentNovelStyle())).applyTo(copy(preset = index, presetLayouts = saved)).normalized()
}

internal fun DocumentNovelStyle.setShareLayout(shared: Boolean): DocumentNovelStyle {
    if (shared == shareLayout) return this
    val saved = presetLayouts + ((if (shareLayout) -1 else preset) to DocumentNovelPresetLayout.capture(this))
    return (saved[if (shared) -1 else preset] ?: DocumentNovelPresetLayout.capture(this))
        .applyTo(copy(shareLayout = shared, presetLayouts = saved)).normalized()
}

internal fun DocumentNovelStyle.addPreset(): DocumentNovelStyle {
    require(extraPresets.size < 26) { "最多保存 32 个阅读预设" }
    val added = DocumentNovelPreset("预设${presets().size}", copy(night = false).colors(), copy(night = true).colors())
    return copy(extraPresets = extraPresets + added).selectPreset(presets().size)
}

internal fun DocumentNovelStyle.removePreset(index: Int): DocumentNovelStyle {
    require(index in documentNovelPresets.size until presets().size)
    fun <T> shift(source: Map<Int, T>, divisor: Int = 1) = buildMap {
        source.forEach { (key, value) ->
            if (key < index * divisor) put(key, value)
            else if (key >= (index + 1) * divisor) put(key - divisor, value)
        }
    }
    val selected = if (preset == index) selectPreset(0) else this
    return selected.copy(preset = if (selected.preset > index) selected.preset - 1 else selected.preset,
        extraPresets = extraPresets.filterIndexed { i, _ -> i != index - documentNovelPresets.size },
        presetNames = shift(selected.presetNames), customColors = shift(selected.customColors, 2),
        presetLayouts = shift(selected.presetLayouts)).normalized()
}
