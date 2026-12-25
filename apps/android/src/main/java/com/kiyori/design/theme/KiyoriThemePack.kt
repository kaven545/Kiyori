package com.kiyori.design.theme

// Declarative Theme Pack schema 1 & built-in showcase presets adapted from
// dsh-Go (MIT, 2026 CikeSeven).

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

enum class KiyoriThemeSurfacePreset(val wireName: String) {
    GLASS("glass"),
    PAPER("paper"),
    FLAT("flat"),
    OUTLINED("outlined"),
    ELEVATED("elevated"),
    ;

    companion object {
        fun parseOrNull(raw: String?): KiyoriThemeSurfacePreset? =
            entries.firstOrNull { it.wireName == raw }
    }
}

enum class KiyoriBackdropPattern(val wireName: String) {
    NONE("none"),
    DOTS("dots"),
    GRID("grid"),
    LINES("lines"),
    DIAGONAL("diagonal"),
    GRAIN("grain"),
    CROSS("cross"),
    WAVES("waves"),
    ;

    companion object {
        fun parseOrNull(raw: String?): KiyoriBackdropPattern? =
            entries.firstOrNull { it.wireName == raw }
    }
}

enum class KiyoriBackdropGradient(val wireName: String) {
    VERTICAL("vertical"),
    DIAGONAL("diagonal"),
    HORIZONTAL("horizontal"),
    RADIAL("radial"),
    ;

    companion object {
        fun parseOrNull(raw: String?): KiyoriBackdropGradient? =
            entries.firstOrNull { it.wireName == raw }
    }
}

enum class KiyoriGlowLayout(val wireName: String) {
    CORNERS("corners"),
    TOP("top"),
    BOTTOM("bottom"),
    CENTER("center"),
    ;

    companion object {
        fun parseOrNull(raw: String?): KiyoriGlowLayout? =
            entries.firstOrNull { it.wireName == raw }
    }
}

enum class KiyoriCornerStyle(val wireName: String) {
    SQUIRCLE("squircle"),
    ROUND("round"),
    BEVEL("bevel"),
    ;

    companion object {
        fun parseOrNull(raw: String?): KiyoriCornerStyle? =
            entries.firstOrNull { it.wireName == raw }
    }
}

enum class KiyoriBubbleCorners(val wireName: String) {
    UNIFORM("uniform"),
    TAIL("tail"),
    LEAF("leaf"),
    ;

    companion object {
        fun parseOrNull(raw: String?): KiyoriBubbleCorners? =
            entries.firstOrNull { it.wireName == raw }
    }
}

@Immutable
data class KiyoriThemeLocalizedText(
    val zh: String? = null,
    val en: String? = null,
) {
    fun resolve(languageCode: String?): String? =
        if (languageCode == null || languageCode.startsWith("zh", ignoreCase = true)) {
            zh ?: en
        } else {
            en ?: zh
        }

    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            zh?.let { put("zh", JsonPrimitive(it)) }
            en?.let { put("en", JsonPrimitive(it)) }
        },
    )
}

@Immutable
data class KiyoriThemeColorOverrides(
    val tokens: Map<String, Int> = emptyMap(),
) {
    val isEmpty: Boolean get() = tokens.isEmpty()

    operator fun get(key: String): Int? = tokens[key]

    fun colorOrNull(key: String): Color? = tokens[key]?.let(::Color)

    fun withToken(key: String, argb: Int?): KiyoriThemeColorOverrides {
        require(key in SUPPORTED_KEYS) { "Unsupported color token: $key" }
        val next = tokens.toMutableMap()
        if (argb == null) next.remove(key) else next[key] = argb
        return KiyoriThemeColorOverrides(next.toMap())
    }

    fun toJsonObject(): JsonObject = JsonObject(
        tokens.entries.sortedBy { it.key }.associate { (k, v) ->
            k to JsonPrimitive(KiyoriThemePack.formatThemeHexColor(v))
        },
    )

    companion object {
        val SUPPORTED_KEYS: Set<String> = linkedSetOf(
            "backdropTop", "backdropBottom", "glowPrimary", "glowSecondary",
            "surface", "onSurface", "onSurfaceVariant", "outline", "outlineVariant",
            "primary", "onPrimary", "primaryContainer", "onPrimaryContainer",
            "userBubble", "onUserBubble", "assistantBubble", "onAssistantBubble",
            "codeWellBg", "codeWellHeader", "codeWellFg", "codeWellBorder",
            "link", "heading", "rule", "userBubbleBorder", "assistantBorder",
            "composerFill", "composerBorder", "sendButton", "onSendButton",
            "inlineCodeBg", "inlineCodeFg", "patternInk",
            "cardFill", "chromeFill", "sheetFill", "hairline", "textTertiary",
            "success", "warning", "danger", "info",
            "syntaxKeyword", "syntaxString", "syntaxNumber", "syntaxComment",
            "syntaxFunction", "syntaxType",
        )
    }
}

@Immutable
data class KiyoriThemePaletteSpec(
    val seed: Int = 0xFF256DB0.toInt(),
    val seedDark: Int? = null,
    val tintHue: Double? = null,
    val tintChroma: Double = 1.0,
    val glowOpacity: Double = 1.0,
    val light: KiyoriThemeColorOverrides = KiyoriThemeColorOverrides(),
    val dark: KiyoriThemeColorOverrides = KiyoriThemeColorOverrides(),
) {
    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            put("seed", JsonPrimitive(KiyoriThemePack.formatThemeHexColor(seed)))
            seedDark?.let { put("seedDark", JsonPrimitive(KiyoriThemePack.formatThemeHexColor(it))) }
            tintHue?.let { put("tintHue", JsonPrimitive(it)) }
            if (tintChroma != 1.0) put("tintChroma", JsonPrimitive(tintChroma))
            if (glowOpacity != 1.0) put("glowOpacity", JsonPrimitive(glowOpacity))
            if (!light.isEmpty) put("light", light.toJsonObject())
            if (!dark.isEmpty) put("dark", dark.toJsonObject())
        },
    )
}

@Immutable
data class KiyoriThemeSurfaceSpec(
    val preset: KiyoriThemeSurfacePreset = KiyoriThemeSurfacePreset.GLASS,
    val chromeBlur: Double? = null,
    val sheetBlur: Double? = null,
    val cardOpacity: Double? = null,
    val pillOpacity: Double? = null,
    val hairlineWidth: Double? = null,
    val rimOpacity: Double? = null,
    val shadowOpacity: Double? = null,
    val backdropImage: String? = null,
    val backdropOpacity: Double = 0.18,
    val backdropRepeat: Boolean = false,
    val backdropAlign: String = "center",
    val backdropBlur: Double = 0.0,
    val backdropAnimate: Boolean = true,
    val pattern: KiyoriBackdropPattern = KiyoriBackdropPattern.NONE,
    val patternOpacity: Double = 0.06,
    val patternScale: Double = 1.0,
    val glowLayout: KiyoriGlowLayout = KiyoriGlowLayout.CORNERS,
    val backdropGradient: KiyoriBackdropGradient = KiyoriBackdropGradient.VERTICAL,
) {
    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            put("preset", JsonPrimitive(preset.wireName))
            chromeBlur?.let { put("chromeBlur", JsonPrimitive(it)) }
            sheetBlur?.let { put("sheetBlur", JsonPrimitive(it)) }
            cardOpacity?.let { put("cardOpacity", JsonPrimitive(it)) }
            pillOpacity?.let { put("pillOpacity", JsonPrimitive(it)) }
            hairlineWidth?.let { put("hairlineWidth", JsonPrimitive(it)) }
            rimOpacity?.let { put("rimOpacity", JsonPrimitive(it)) }
            shadowOpacity?.let { put("shadowOpacity", JsonPrimitive(it)) }
            backdropImage?.let { put("backdropImage", JsonPrimitive(it)) }
            if (backdropOpacity != 0.18) put("backdropOpacity", JsonPrimitive(backdropOpacity))
            if (backdropRepeat) put("backdropRepeat", JsonPrimitive(true))
            if (backdropAlign != "center") put("backdropAlign", JsonPrimitive(backdropAlign))
            if (backdropBlur != 0.0) put("backdropBlur", JsonPrimitive(backdropBlur))
            if (!backdropAnimate) put("backdropAnimate", JsonPrimitive(false))
            if (pattern != KiyoriBackdropPattern.NONE) put("pattern", JsonPrimitive(pattern.wireName))
            if (patternOpacity != 0.06) put("patternOpacity", JsonPrimitive(patternOpacity))
            if (patternScale != 1.0) put("patternScale", JsonPrimitive(patternScale))
            if (glowLayout != KiyoriGlowLayout.CORNERS) put("glowLayout", JsonPrimitive(glowLayout.wireName))
            if (backdropGradient != KiyoriBackdropGradient.VERTICAL) {
                put("backdropGradient", JsonPrimitive(backdropGradient.wireName))
            }
        },
    )
}

@Immutable
data class KiyoriThemeTypographySpec(
    val uiFont: String = "system",
    val readingFont: String = "system",
    val headingFont: String = "system",
    val codeFont: String = "JetBrainsMono",
    val readingScale: Double = 1.0,
    val readingLineHeight: Double = 1.55,
    val readingLetterSpacing: Double = 0.0,
    val headingScale: Double = 1.0,
    val headingLetterSpacing: Double = 0.0,
    val headingWeight: Int? = null,
    val codeScale: Double = 1.0,
) {
    val isDefault: Boolean
        get() = uiFont == "system" && readingFont == "system" && headingFont == "system" &&
            codeFont == "JetBrainsMono" && readingScale == 1.0 && readingLineHeight == 1.55 &&
            readingLetterSpacing == 0.0 && headingScale == 1.0 && headingLetterSpacing == 0.0 &&
            headingWeight == null && codeScale == 1.0

    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            if (uiFont != "system") put("uiFont", JsonPrimitive(uiFont))
            if (readingFont != "system") put("readingFont", JsonPrimitive(readingFont))
            if (headingFont != "system") put("headingFont", JsonPrimitive(headingFont))
            if (codeFont != "JetBrainsMono") put("codeFont", JsonPrimitive(codeFont))
            if (readingScale != 1.0) put("readingScale", JsonPrimitive(readingScale))
            if (readingLineHeight != 1.55) put("readingLineHeight", JsonPrimitive(readingLineHeight))
            if (readingLetterSpacing != 0.0) put("readingLetterSpacing", JsonPrimitive(readingLetterSpacing))
            if (headingScale != 1.0) put("headingScale", JsonPrimitive(headingScale))
            if (headingLetterSpacing != 0.0) put("headingLetterSpacing", JsonPrimitive(headingLetterSpacing))
            headingWeight?.let { put("headingWeight", JsonPrimitive(it)) }
            if (codeScale != 1.0) put("codeScale", JsonPrimitive(codeScale))
        },
    )
}

@Immutable
data class KiyoriThemeShapeSpec(
    val cornerScale: Double = 1.0,
    val cornerStyle: KiyoriCornerStyle = KiyoriCornerStyle.SQUIRCLE,
    val bubbleCorners: KiyoriBubbleCorners = KiyoriBubbleCorners.UNIFORM,
    val bubbleRadius: Double? = null,
    val cardRadius: Double? = null,
    val codeRadius: Double? = null,
    val composerRadius: Double? = null,
    val bubblePadH: Double = 16.0,
    val bubblePadV: Double = 8.0,
    val borderWidth: Double = 0.5,
    val turnGap: Double = 24.0,
    val inTurnGap: Double = 8.0,
    val gutter: Double = 16.0,
) {
    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            if (cornerScale != 1.0) put("cornerScale", JsonPrimitive(cornerScale))
            if (cornerStyle != KiyoriCornerStyle.SQUIRCLE) put("cornerStyle", JsonPrimitive(cornerStyle.wireName))
            if (bubbleCorners != KiyoriBubbleCorners.UNIFORM) put("bubbleCorners", JsonPrimitive(bubbleCorners.wireName))
            bubbleRadius?.let { put("bubbleRadius", JsonPrimitive(it)) }
            cardRadius?.let { put("cardRadius", JsonPrimitive(it)) }
            codeRadius?.let { put("codeRadius", JsonPrimitive(it)) }
            composerRadius?.let { put("composerRadius", JsonPrimitive(it)) }
            if (bubblePadH != 16.0) put("bubblePadH", JsonPrimitive(bubblePadH))
            if (bubblePadV != 8.0) put("bubblePadV", JsonPrimitive(bubblePadV))
            if (borderWidth != 0.5) put("borderWidth", JsonPrimitive(borderWidth))
            if (turnGap != 24.0) put("turnGap", JsonPrimitive(turnGap))
            if (inTurnGap != 8.0) put("inTurnGap", JsonPrimitive(inTurnGap))
            if (gutter != 16.0) put("gutter", JsonPrimitive(gutter))
        },
    )
}

@Immutable
data class KiyoriThemeComponentSpec(
    val headerStyle: String = "glass",
    val headerTitleFont: String = "ui",
    val composerStyle: String = "floatingGlass",
    val composerHint: KiyoriThemeLocalizedText? = null,
    val sendButtonStyle: String = "primary",
    val sendButtonShape: String = "circle",
    val userBubbleStyle: String = "soft",
    val userLabel: KiyoriThemeLocalizedText? = null,
    val userAvatar: String? = null,
    val assistantStyle: String = "plain",
    val assistantLabel: KiyoriThemeLocalizedText? = null,
    val assistantAvatar: String? = null,
    val useReadingFontForReply: Boolean = false,
    val headingStyle: String = "plain",
    val bulletStyle: String = "dot",
    val turnDivider: String = "none",
    val suggestionCardStyle: String = "glass",
    val codeBlockStyle: String = "well",
    val codeHeaderStyle: String = "bar",
) {
    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            if (headerStyle != "glass") put("headerStyle", JsonPrimitive(headerStyle))
            if (headerTitleFont != "ui") put("headerTitleFont", JsonPrimitive(headerTitleFont))
            if (composerStyle != "floatingGlass") put("composerStyle", JsonPrimitive(composerStyle))
            composerHint?.let { put("composerHint", it.toJsonObject()) }
            if (sendButtonStyle != "primary") put("sendButtonStyle", JsonPrimitive(sendButtonStyle))
            if (sendButtonShape != "circle") put("sendButtonShape", JsonPrimitive(sendButtonShape))
            if (userBubbleStyle != "soft") put("userBubbleStyle", JsonPrimitive(userBubbleStyle))
            userLabel?.let { put("userLabel", it.toJsonObject()) }
            userAvatar?.let { put("userAvatar", JsonPrimitive(it)) }
            if (assistantStyle != "plain") put("assistantStyle", JsonPrimitive(assistantStyle))
            assistantLabel?.let { put("assistantLabel", it.toJsonObject()) }
            assistantAvatar?.let { put("assistantAvatar", JsonPrimitive(it)) }
            if (useReadingFontForReply) put("useReadingFontForReply", JsonPrimitive(true))
            if (headingStyle != "plain") put("headingStyle", JsonPrimitive(headingStyle))
            if (bulletStyle != "dot") put("bulletStyle", JsonPrimitive(bulletStyle))
            if (turnDivider != "none") put("turnDivider", JsonPrimitive(turnDivider))
            if (suggestionCardStyle != "glass") put("suggestionCardStyle", JsonPrimitive(suggestionCardStyle))
            if (codeBlockStyle != "well") put("codeBlockStyle", JsonPrimitive(codeBlockStyle))
            if (codeHeaderStyle != "bar") put("codeHeaderStyle", JsonPrimitive(codeHeaderStyle))
        },
    )
}

@Immutable
data class KiyoriThemeEmptyStateSpec(
    val layout: String = "centered",
    val heroStyle: String = "badge",
    val heroImage: String? = null,
    val heroGlyph: String? = null,
    val heroScale: Double = 1.0,
    val greeting: KiyoriThemeLocalizedText? = null,
    val subtitle: KiyoriThemeLocalizedText? = null,
    val useReadingFontForGreeting: Boolean = false,
    val showConnectedSubtitle: Boolean = true,
    val suggestionsDisplay: String = "expanded",
) {
    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            if (layout != "centered") put("layout", JsonPrimitive(layout))
            if (heroStyle != "badge") put("heroStyle", JsonPrimitive(heroStyle))
            heroImage?.let { put("heroImage", JsonPrimitive(it)) }
            heroGlyph?.let { put("heroGlyph", JsonPrimitive(it)) }
            if (heroScale != 1.0) put("heroScale", JsonPrimitive(heroScale))
            greeting?.let { put("greeting", it.toJsonObject()) }
            subtitle?.let { put("subtitle", it.toJsonObject()) }
            if (useReadingFontForGreeting) put("useReadingFontForGreeting", JsonPrimitive(true))
            if (!showConnectedSubtitle) put("showConnectedSubtitle", JsonPrimitive(false))
            if (suggestionsDisplay != "expanded") put("suggestionsDisplay", JsonPrimitive(suggestionsDisplay))
        },
    )
}

/**
 * Kiyori 声明式主题包（兼容 dsh-Go schema 1 规范）。
 */
@Immutable
data class KiyoriThemePack(
    val id: String,
    val name: String,
    val titleZh: String? = null,
    val titleEn: String? = null,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val author: String? = null,
    val license: String? = null,
    val source: String? = null,
    val builtIn: Boolean = false,
    val palette: KiyoriThemePaletteSpec = KiyoriThemePaletteSpec(),
    val surfaces: KiyoriThemeSurfaceSpec = KiyoriThemeSurfaceSpec(),
    val typography: KiyoriThemeTypographySpec = KiyoriThemeTypographySpec(),
    val shapes: KiyoriThemeShapeSpec = KiyoriThemeShapeSpec(),
    val components: KiyoriThemeComponentSpec = KiyoriThemeComponentSpec(),
    val emptyState: KiyoriThemeEmptyStateSpec = KiyoriThemeEmptyStateSpec(),
    val folderPath: String? = null,
    val assetRevision: Int = 0,
    val unsupportedNotices: List<String> = emptyList(),
) {
    fun displayName(languageCode: String? = null): String =
        KiyoriThemeLocalizedText(zh = titleZh, en = titleEn).resolve(languageCode) ?: name

    val referencedImages: Set<String>
        get() = buildSet {
            surfaces.backdropImage?.let(::add)
            components.userAvatar?.let(::add)
            components.assistantAvatar?.let(::add)
            emptyState.heroImage?.let(::add)
        }

    val referencedFonts: Set<String>
        get() = buildSet {
            listOf(typography.uiFont, typography.readingFont, typography.headingFont, typography.codeFont)
                .filter { it !in BUILTIN_FONT_ROLES }
                .forEach(::add)
        }

    /** 序列化为展开继承后的标准 schema 1 JSON（不再包含 extends）。 */
    fun toJsonObject(): JsonObject = JsonObject(
        buildMap {
            put("schema", JsonPrimitive(SCHEMA_VERSION))
            put("id", JsonPrimitive(publicThemeIdFor(id)))
            put("name", JsonPrimitive(name))
            if (titleZh != null || titleEn != null) {
                put("title", KiyoriThemeLocalizedText(zh = titleZh, en = titleEn).toJsonObject())
            }
            if (description.isNotEmpty()) put("description", JsonPrimitive(description))
            if (tags.isNotEmpty()) put("tags", JsonArray(tags.map(::JsonPrimitive)))
            author?.let { put("author", JsonPrimitive(it)) }
            license?.let { put("license", JsonPrimitive(it)) }
            source?.let { put("source", JsonPrimitive(it)) }
            put("palette", palette.toJsonObject())
            put("surfaces", surfaces.toJsonObject())
            if (!typography.isDefault) put("typography", typography.toJsonObject())
            val shapeObj = shapes.toJsonObject()
            if (shapeObj.isNotEmpty()) put("shapes", shapeObj)
            val compObj = components.toJsonObject()
            if (compObj.isNotEmpty()) put("components", compObj)
            val emptyObj = emptyState.toJsonObject()
            if (emptyObj.isNotEmpty()) put("emptyState", emptyObj)
        },
    )

    fun toPrettyJson(): String = PRETTY_JSON.encodeToString(JsonObject.serializer(), toJsonObject())

    companion object {
        const val SCHEMA_VERSION: Int = 1
        const val USER_THEME_PREFIX: String = "user-"
        const val DEFAULT_MIST_ID: String = "kiyori-mist"

        val BUILTIN_FONT_ROLES: Set<String> = setOf("system", "serif", "mono", "JetBrainsMono", "monospace")
        val ALLOWED_IMAGE_EXTENSIONS: List<String> = listOf(".png", ".webp", ".gif")
        val ALLOWED_FONT_EXTENSIONS: List<String> = listOf(".ttf", ".otf")

        private val THEME_ID_REGEX = Regex("^[a-z0-9]+(?:-[a-z0-9]+)*$")
        private val HEX_COLOR_REGEX = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
        private val ASSET_NAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$")
        private val PRETTY_JSON = Json { prettyPrint = true }

        fun isUserThemeId(id: String): Boolean = id.startsWith(USER_THEME_PREFIX)
        fun userThemeIdFor(publicId: String): String = "$USER_THEME_PREFIX$publicId"
        fun publicThemeIdFor(localId: String): String =
            if (isUserThemeId(localId)) localId.removePrefix(USER_THEME_PREFIX) else localId

        fun isValidThemeId(id: String?): Boolean =
            id != null && id.length <= 40 && THEME_ID_REGEX.matches(id)

        fun isSafeAssetName(name: String?, allowedExtensions: List<String>): Boolean {
            if (name.isNullOrEmpty() || name.length > 80) return false
            if (!ASSET_NAME_REGEX.matches(name) || name.contains("..")) return false
            val lower = name.lowercase()
            return allowedExtensions.any { lower.endsWith(it) }
        }

        fun parseThemeHexColor(raw: String?): Int? {
            if (raw == null) return null
            val trimmed = raw.trim()
            if (!HEX_COLOR_REGEX.matches(trimmed)) return null
            val hex = trimmed.substring(1)
            val value = hex.toLongOrNull(16) ?: return null
            return if (hex.length == 6) {
                (0xFF000000L or value).toInt()
            } else {
                value.toInt()
            }
        }

        fun formatThemeHexColor(argb: Int, includeAlpha: Boolean = false): String {
            val unsigned = argb.toLong() and 0xFFFFFFFFL
            return if (!includeAlpha && (unsigned ushr 24) == 0xFFL) {
                "#%06X".format(unsigned and 0xFFFFFFL)
            } else {
                "#%08X".format(unsigned)
            }
        }

        /** 纸墨书卷（Paper & Ink） */
        val Paper = KiyoriThemePack(
            id = "paper",
            name = "纸墨书卷",
            titleZh = "纸墨书卷",
            titleEn = "Paper & Ink",
            description = "宣纸的细颗粒、朱砂印章、衬线长文与书页三点分隔。",
            tags = listOf("纸墨", "阅读", "衬线"),
            license = "MIT",
            builtIn = true,
            palette = KiyoriThemePaletteSpec(
                seed = 0xFFA14732.toInt(),
                seedDark = 0xFFE4A58C.toInt(),
                tintHue = 74.0,
                tintChroma = 0.30,
                glowOpacity = 0.0,
                light = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFFF7F4EC.toInt(),
                        "backdropBottom" to 0xFFF3EEE2.toInt(),
                        "surface" to 0xFFF7F4EC.toInt(),
                        "onSurface" to 0xFF1F1D19.toInt(),
                        "onSurfaceVariant" to 0xFF5A544B.toInt(),
                        "outlineVariant" to 0xFFDDD6C8.toInt(),
                        "primaryContainer" to 0xFFF5E4DA.toInt(),
                        "onPrimaryContainer" to 0xFF52271D.toInt(),
                        "heading" to 0xFF2B221C.toInt(),
                        "link" to 0xFF33577A.toInt(),
                        "rule" to 0xFFA14732.toInt(),
                        "userBubble" to 0xFFEAE3D4.toInt(),
                        "onUserBubble" to 0xFF1F1E1B.toInt(),
                        "composerFill" to 0xFFFBF8F1.toInt(),
                        "composerBorder" to 0xFFD6CEC0.toInt(),
                        "codeWellBg" to 0xFFEFEBE1.toInt(),
                        "codeWellHeader" to 0xFFE7E1D4.toInt(),
                        "patternInk" to 0xFF5A4A3A.toInt(),
                    ),
                ),
                dark = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFF181614.toInt(),
                        "backdropBottom" to 0xFF141210.toInt(),
                        "surface" to 0xFF181614.toInt(),
                        "onSurface" to 0xFFECE7DE.toInt(),
                        "onSurfaceVariant" to 0xFFB4ACA0.toInt(),
                        "outlineVariant" to 0xFF332E29.toInt(),
                        "primaryContainer" to 0xFF4F352C.toInt(),
                        "onPrimaryContainer" to 0xFFF1DFD5.toInt(),
                        "heading" to 0xFFF2E7D8.toInt(),
                        "rule" to 0xFFE4A58C.toInt(),
                        "userBubble" to 0xFF2F2A25.toInt(),
                        "onUserBubble" to 0xFFECE9E2.toInt(),
                        "composerFill" to 0xFF211E1A.toInt(),
                        "composerBorder" to 0xFF3B352E.toInt(),
                        "codeWellBg" to 0xFF211E1B.toInt(),
                        "codeWellHeader" to 0xFF282420.toInt(),
                        "patternInk" to 0xFFE8DCC8.toInt(),
                    ),
                ),
            ),
            surfaces = KiyoriThemeSurfaceSpec(
                preset = KiyoriThemeSurfacePreset.PAPER,
                hairlineWidth = 1.0,
                pattern = KiyoriBackdropPattern.GRAIN,
                patternOpacity = 0.05,
            ),
            typography = KiyoriThemeTypographySpec(
                readingFont = "serif",
                headingFont = "serif",
                readingLineHeight = 1.72,
                readingLetterSpacing = 0.2,
                headingScale = 1.12,
                headingWeight = 600,
            ),
            shapes = KiyoriThemeShapeSpec(cornerScale = 0.7, borderWidth = 1.0, turnGap = 30.0),
            components = KiyoriThemeComponentSpec(
                headerStyle = "ghost",
                composerStyle = "solidPaper",
                sendButtonStyle = "ink",
                sendButtonShape = "squircle",
                useReadingFontForReply = true,
                turnDivider = "dots",
                headingStyle = "underline",
                composerHint = KiyoriThemeLocalizedText(zh = "落笔…", en = "Write…"),
            ),
            emptyState = KiyoriThemeEmptyStateSpec(
                heroStyle = "seal",
                heroGlyph = "墨",
                useReadingFontForGreeting = true,
                showConnectedSubtitle = false,
                greeting = KiyoriThemeLocalizedText(zh = "见字如面", en = "Pen to paper"),
            ),
        )

        /** 竹韵青瓷（Bamboo Celadon） */
        val BambooCeladon = KiyoriThemePack(
            id = "bamboo-celadon",
            name = "竹韵青瓷",
            titleZh = "竹韵青瓷",
            titleEn = "Bamboo Celadon",
            description = "一汪青瓷釉色自天光晕开，暗浮水波与竹叶气泡，清雅静谧。",
            tags = listOf("国风", "青瓷", "雅致"),
            license = "MIT",
            builtIn = true,
            palette = KiyoriThemePaletteSpec(
                seed = 0xFF2B6A58.toInt(),
                seedDark = 0xFF7FC7B0.toInt(),
                tintHue = 162.0,
                tintChroma = 0.42,
                glowOpacity = 0.62,
                light = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFFEBF4EF.toInt(),
                        "backdropBottom" to 0xFFF7FAF8.toInt(),
                        "glowPrimary" to 0xFFA2D6C4.toInt(),
                        "glowSecondary" to 0xFFCBE2E8.toInt(),
                        "chromeFill" to 0xCCF4FAF6.toInt(),
                        "heading" to 0xFF194B3E.toInt(),
                        "link" to 0xFF1F6A62.toInt(),
                        "userBubble" to 0xFFD9EAE2.toInt(),
                        "onUserBubble" to 0xFF14322A.toInt(),
                        "patternInk" to 0xFF2B6A58.toInt(),
                    ),
                ),
                dark = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFF111A17.toInt(),
                        "backdropBottom" to 0xFF17211D.toInt(),
                        "glowPrimary" to 0xFF2E6B58.toInt(),
                        "glowSecondary" to 0xFF2A4E59.toInt(),
                        "chromeFill" to 0xCC182420.toInt(),
                        "heading" to 0xFF9BE0C9.toInt(),
                        "link" to 0xFF7FC7B0.toInt(),
                        "userBubble" to 0xFF21332C.toInt(),
                        "onUserBubble" to 0xFFE4EFEA.toInt(),
                        "patternInk" to 0xFF7FC7B0.toInt(),
                    ),
                ),
            ),
            surfaces = KiyoriThemeSurfaceSpec(
                preset = KiyoriThemeSurfacePreset.GLASS,
                chromeBlur = 14.0,
                cardOpacity = 0.72,
                hairlineWidth = 0.8,
                pattern = KiyoriBackdropPattern.WAVES,
                patternOpacity = 0.045,
                patternScale = 1.25,
                glowLayout = KiyoriGlowLayout.CENTER,
                backdropGradient = KiyoriBackdropGradient.RADIAL,
            ),
            typography = KiyoriThemeTypographySpec(
                readingFont = "serif",
                headingFont = "serif",
                readingLineHeight = 1.66,
                headingScale = 1.08,
            ),
            shapes = KiyoriThemeShapeSpec(
                cornerScale = 1.05,
                borderWidth = 0.8,
                turnGap = 26.0,
                bubbleCorners = KiyoriBubbleCorners.LEAF,
            ),
            components = KiyoriThemeComponentSpec(
                userBubbleStyle = "outlined",
                assistantStyle = "leftRule",
                useReadingFontForReply = true,
                headingStyle = "marker",
                bulletStyle = "diamond",
            ),
            emptyState = KiyoriThemeEmptyStateSpec(
                heroStyle = "glyph",
                heroGlyph = "竹",
                heroScale = 1.1,
                greeting = KiyoriThemeLocalizedText(zh = "清风徐来", en = "A quiet breeze"),
            ),
        )

        /** 极夜终端（Terminal Noir） */
        val TerminalNoir = KiyoriThemePack(
            id = "terminal-noir",
            name = "极夜终端",
            titleZh = "极夜终端",
            titleEn = "Terminal Noir",
            description = "切角荧光线框、精密坐标网格与全等宽工程排版。",
            tags = listOf("终端", "等宽", "极简"),
            license = "MIT",
            builtIn = true,
            palette = KiyoriThemePaletteSpec(
                seed = 0xFF0D736A.toInt(),
                seedDark = 0xFF2DD4BF.toInt(),
                tintHue = 192.0,
                tintChroma = 0.16,
                glowOpacity = 0.16,
                light = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFFF2F5F4.toInt(),
                        "backdropBottom" to 0xFFECF1F0.toInt(),
                        "chromeFill" to 0xF0F4F7F6.toInt(),
                        "userBubble" to 0xFFE3ECEA.toInt(),
                        "onUserBubble" to 0xFF102422.toInt(),
                        "patternInk" to 0xFF0D736A.toInt(),
                    ),
                ),
                dark = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFF0B1012.toInt(),
                        "backdropBottom" to 0xFF10171B.toInt(),
                        "surface" to 0xFF0B1012.toInt(),
                        "chromeFill" to 0xF00E1518.toInt(),
                        "onSurface" to 0xFFE2ECEB.toInt(),
                        "onSurfaceVariant" to 0xFF94AEB0.toInt(),
                        "outlineVariant" to 0xFF25353B.toInt(),
                        "userBubble" to 0xFF142428.toInt(),
                        "onUserBubble" to 0xFFD9F3EE.toInt(),
                        "patternInk" to 0xFF2DD4BF.toInt(),
                    ),
                ),
            ),
            surfaces = KiyoriThemeSurfaceSpec(
                preset = KiyoriThemeSurfacePreset.OUTLINED,
                hairlineWidth = 1.0,
                pattern = KiyoriBackdropPattern.GRID,
                patternOpacity = 0.055,
                patternScale = 1.1,
            ),
            typography = KiyoriThemeTypographySpec(
                uiFont = "mono",
                readingFont = "mono",
                headingFont = "mono",
                readingLineHeight = 1.5,
            ),
            shapes = KiyoriThemeShapeSpec(
                cornerScale = 0.5,
                cornerStyle = KiyoriCornerStyle.BEVEL,
                bubbleRadius = 10.0,
                cardRadius = 10.0,
                codeRadius = 8.0,
                composerRadius = 12.0,
                borderWidth = 1.0,
                turnGap = 20.0,
                inTurnGap = 6.0,
                gutter = 14.0,
            ),
            components = KiyoriThemeComponentSpec(
                headerStyle = "outlined",
                composerStyle = "outlined",
                sendButtonShape = "square",
                userBubbleStyle = "outlined",
                assistantStyle = "leftRule",
                useReadingFontForReply = true,
                turnDivider = "dashed",
                headingStyle = "accent",
                bulletStyle = "dash",
                headerTitleFont = "code",
            ),
            emptyState = KiyoriThemeEmptyStateSpec(
                heroStyle = "glyph",
                heroGlyph = ">_",
                greeting = KiyoriThemeLocalizedText(zh = "就绪", en = "Ready"),
            ),
        )

        /** 落樱手账（Sakura Journal） */
        val SakuraCard = KiyoriThemePack(
            id = "sakura-card",
            name = "落樱手账",
            titleZh = "落樱手账",
            titleEn = "Sakura Journal",
            description = "斜向樱粉柔光与点阵手账纸，大圆角卡片柔和轻盈。",
            tags = listOf("手账", "卡片", "柔和"),
            license = "MIT",
            builtIn = true,
            palette = KiyoriThemePaletteSpec(
                seed = 0xFFB85A7C.toInt(),
                seedDark = 0xFFF2A7C3.toInt(),
                tintHue = 342.0,
                tintChroma = 0.65,
                glowOpacity = 0.85,
                light = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFFFDF5F8.toInt(),
                        "backdropBottom" to 0xFFF9EEF4.toInt(),
                        "glowPrimary" to 0xFFF5BFD3.toInt(),
                        "glowSecondary" to 0xFFE3D2F6.toInt(),
                        "chromeFill" to 0xD4FFF7FA.toInt(),
                        "userBubble" to 0xFFF6E2EA.toInt(),
                        "onUserBubble" to 0xFF361A26.toInt(),
                        "patternInk" to 0xFFB85A7C.toInt(),
                    ),
                ),
                dark = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFF1B1418.toInt(),
                        "backdropBottom" to 0xFF23191F.toInt(),
                        "glowPrimary" to 0xFF7D3E56.toInt(),
                        "glowSecondary" to 0xFF56426B.toInt(),
                        "chromeFill" to 0xCC241A1F.toInt(),
                        "userBubble" to 0xFF392630.toInt(),
                        "onUserBubble" to 0xFFF6E6ED.toInt(),
                        "patternInk" to 0xFFF2A7C3.toInt(),
                    ),
                ),
            ),
            surfaces = KiyoriThemeSurfaceSpec(
                preset = KiyoriThemeSurfacePreset.GLASS,
                cardOpacity = 0.78,
                rimOpacity = 0.9,
                shadowOpacity = 0.5,
                pattern = KiyoriBackdropPattern.DOTS,
                patternOpacity = 0.11,
                patternScale = 0.8,
                backdropGradient = KiyoriBackdropGradient.DIAGONAL,
            ),
            shapes = KiyoriThemeShapeSpec(
                cornerScale = 1.32,
                borderWidth = 0.6,
                bubbleCorners = KiyoriBubbleCorners.TAIL,
            ),
            components = KiyoriThemeComponentSpec(
                assistantStyle = "card",
                codeBlockStyle = "card",
                headingStyle = "marker",
                bulletStyle = "diamond",
            ),
            emptyState = KiyoriThemeEmptyStateSpec(
                heroStyle = "badge",
                heroScale = 1.15,
                subtitle = KiyoriThemeLocalizedText(zh = "今天想记点什么？", en = "What would you like to note down?"),
            ),
        )

        /** 琥珀咖啡馆（Amber Café） */
        val AmberCafe = KiyoriThemePack(
            id = "amber-cafe",
            name = "琥珀咖啡馆",
            titleZh = "琥珀咖啡馆",
            titleEn = "Amber Café",
            description = "暖调琥珀微光、浮雕燕麦卡片与细腻纸纹，舒适沉静。",
            tags = listOf("暖调", "舒适", "卡片"),
            license = "MIT",
            builtIn = true,
            palette = KiyoriThemePaletteSpec(
                seed = 0xFF9A5B1F.toInt(),
                seedDark = 0xFFE8B272.toInt(),
                tintHue = 52.0,
                tintChroma = 0.45,
                glowOpacity = 0.62,
                light = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFFFBF6EE.toInt(),
                        "backdropBottom" to 0xFFF2E8D8.toInt(),
                        "glowPrimary" to 0xFFF0CFA6.toInt(),
                        "glowSecondary" to 0xFFEADBC4.toInt(),
                        "chromeFill" to 0xFFFFFAF1.toInt(),
                        "userBubble" to 0xFFF0E2CC.toInt(),
                        "onUserBubble" to 0xFF2C1E12.toInt(),
                        "patternInk" to 0xFF6B4423.toInt(),
                    ),
                ),
                dark = KiyoriThemeColorOverrides(
                    mapOf(
                        "backdropTop" to 0xFF191410.toInt(),
                        "backdropBottom" to 0xFF211A14.toInt(),
                        "glowPrimary" to 0xFF704922.toInt(),
                        "glowSecondary" to 0xFF4F3D2D.toInt(),
                        "chromeFill" to 0xFF231C16.toInt(),
                        "userBubble" to 0xFF33271D.toInt(),
                        "onUserBubble" to 0xFFF3E9DE.toInt(),
                        "patternInk" to 0xFFE8C9A0.toInt(),
                    ),
                ),
            ),
            surfaces = KiyoriThemeSurfaceSpec(
                preset = KiyoriThemeSurfacePreset.ELEVATED,
                hairlineWidth = 0.8,
                shadowOpacity = 0.75,
                pattern = KiyoriBackdropPattern.GRAIN,
                patternOpacity = 0.035,
                glowLayout = KiyoriGlowLayout.TOP,
                backdropGradient = KiyoriBackdropGradient.DIAGONAL,
            ),
            typography = KiyoriThemeTypographySpec(
                readingFont = "serif",
                headingFont = "serif",
                readingLineHeight = 1.64,
                headingWeight = 700,
            ),
            shapes = KiyoriThemeShapeSpec(cornerScale = 1.1, borderWidth = 0.8),
            components = KiyoriThemeComponentSpec(
                headerStyle = "minimal",
                composerStyle = "solidPaper",
                sendButtonStyle = "tonal",
                sendButtonShape = "squircle",
                assistantStyle = "quote",
                useReadingFontForReply = true,
                turnDivider = "hairline",
                headingStyle = "underline",
                bulletStyle = "square",
            ),
            emptyState = KiyoriThemeEmptyStateSpec(
                layout = "compact",
                heroStyle = "badge",
                greeting = KiyoriThemeLocalizedText(zh = "坐一会儿，慢慢聊", en = "Stay a while"),
            ),
        )

        val builtIns: List<KiyoriThemePack> = listOf(Paper, BambooCeladon, TerminalNoir, SakuraCard, AmberCafe)

        fun builtInById(id: String?): KiyoriThemePack? =
            if (id.isNullOrBlank()) null else builtIns.firstOrNull { it.id == id }

        private val TOP_LEVEL_KEYS = setOf(
            "schema", "id", "name", "title", "description", "tags", "author", "license", "source",
            "extends", "palette", "surfaces", "typography", "shapes", "components", "emptyState",
        )

        /**
         * 严格解析 schema 1 的 `theme.json`（含 `extends` 继承展开与显式 `null` 归零规则）。
         * 遇到未知字段、越界数值、非法颜色或未知 `extends` 一律抛出 [IllegalArgumentException]。
         */
        fun parseJsonObject(root: JsonObject): KiyoriThemePack {
            for (k in root.keys) {
                require(k in TOP_LEVEL_KEYS) { "Unsupported top-level key: $k" }
            }
            val schema = (root["schema"] as? JsonPrimitive)?.intOrNull
            require(schema == SCHEMA_VERSION) { "schema must be $SCHEMA_VERSION" }

            val id = (root["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            require(isValidThemeId(id)) { "Invalid theme id: $id" }
            val name = (root["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            require(!name.isNullOrEmpty() && name.length <= 120) { "name must be 1..120 chars" }

            val extendsId = (root["extends"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val mergedRoot = if (extendsId != null) {
                val basePack = builtInById(extendsId)
                    ?: throw IllegalArgumentException("Unknown built-in theme in extends: $extendsId")
                mergeThemeJson(basePack.toJsonObject(), root)
            } else {
                root
            }

            val title = parseLocalizedText(mergedRoot["title"], "title", 120)
            val description = (mergedRoot["description"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
            require(description.length <= 512) { "description exceeds 512 chars" }

            val tags = parseTags(mergedRoot["tags"])
            val author = (mergedRoot["author"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.also {
                require(it.length <= 256) { "author exceeds 256 chars" }
            }
            val license = (mergedRoot["license"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.also {
                require(it.length <= 100) { "license exceeds 100 chars" }
            }
            val source = (mergedRoot["source"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.also {
                require(it.startsWith("https://") && it.length <= 512) { "source must be https URL" }
            }

            val palette = parsePalette(mergedRoot["palette"])
            val surfaces = parseSurfaces(mergedRoot["surfaces"])
            val typography = parseTypography(mergedRoot["typography"])
            val shapes = parseShapes(mergedRoot["shapes"])
            val components = parseComponents(mergedRoot["components"])
            val emptyState = parseEmptyState(mergedRoot["emptyState"])

            val notices = buildList {
                if (surfaces.backdropAnimate && surfaces.backdropImage?.endsWith(".gif", ignoreCase = true) == true) {
                    add("动态 GIF 背景在部分设备上按首帧静态渲染")
                }
                if (components.userAvatar != null || components.assistantAvatar != null) {
                    add("主题包内头像仅作装饰参考，不覆盖用户自设头像")
                }
            }

            return KiyoriThemePack(
                id = id!!,
                name = name,
                titleZh = title?.zh,
                titleEn = title?.en,
                description = description,
                tags = tags,
                author = author,
                license = license,
                source = source,
                builtIn = false,
                palette = palette,
                surfaces = surfaces,
                typography = typography,
                shapes = shapes,
                components = components,
                emptyState = emptyState,
                unsupportedNotices = notices,
            )
        }

        private fun mergeThemeJson(base: JsonObject, override: JsonObject): JsonObject {
            val sectionKeys = setOf("palette", "surfaces", "typography", "shapes", "components", "emptyState")
            return JsonObject(
                buildMap {
                    for ((k, v) in override) {
                        if (k == "extends") continue
                        if (k !in sectionKeys) {
                            put(k, v)
                        }
                    }
                    for (sec in sectionKeys) {
                        val baseVal = base[sec]
                        val overVal = override[sec]
                        when {
                            overVal == null -> if (baseVal != null) put(sec, baseVal)
                            overVal is JsonNull -> Unit // null resets section to default
                            overVal is JsonObject && baseVal is JsonObject -> put(sec, deepMergeObjects(baseVal, overVal))
                            else -> put(sec, overVal)
                        }
                    }
                },
            )
        }

        private fun deepMergeObjects(base: JsonObject, override: JsonObject): JsonObject = JsonObject(
            buildMap {
                putAll(base)
                for ((k, v) in override) {
                    when {
                        v is JsonNull -> remove(k)
                        v is JsonObject && this[k] is JsonObject -> put(k, deepMergeObjects(this[k] as JsonObject, v))
                        else -> put(k, v)
                    }
                }
            },
        )

        private fun parseLocalizedText(el: JsonElement?, path: String, maxLen: Int): KiyoriThemeLocalizedText? {
            if (el == null || el is JsonNull) return null
            val obj = el as? JsonObject ?: throw IllegalArgumentException("$path must be object")
            for (k in obj.keys) {
                require(k == "zh" || k == "en") { "$path.$k unsupported" }
            }
            val zh = (obj["zh"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            val en = (obj["en"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            if (zh != null) require(zh.isNotEmpty() && zh.length <= maxLen) { "$path.zh invalid length" }
            if (en != null) require(en.isNotEmpty() && en.length <= maxLen) { "$path.en invalid length" }
            require(zh != null || en != null) { "$path requires zh or en" }
            return KiyoriThemeLocalizedText(zh = zh, en = en)
        }

        private fun parseTags(el: JsonElement?): List<String> {
            if (el == null || el is JsonNull) return emptyList()
            val arr = el as? JsonArray ?: throw IllegalArgumentException("tags must be array")
            require(arr.size <= 8) { "tags max 8 items" }
            val result = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            for (item in arr) {
                val tag = (item as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                    ?: throw IllegalArgumentException("tag must be string")
                require(tag.isNotEmpty() && tag.length <= 32) { "tag length 1..32" }
                require(seen.add(tag)) { "duplicate tag: $tag" }
                result.add(tag)
            }
            return result
        }

        private fun parseColorOverrides(el: JsonElement?, path: String): KiyoriThemeColorOverrides {
            if (el == null || el is JsonNull) return KiyoriThemeColorOverrides()
            val obj = el as? JsonObject ?: throw IllegalArgumentException("$path must be object")
            val map = linkedMapOf<String, Int>()
            for ((k, v) in obj) {
                require(k in KiyoriThemeColorOverrides.SUPPORTED_KEYS) { "$path.$k unsupported color token" }
                if (v is JsonNull) continue
                val str = (v as? JsonPrimitive)?.takeIf { it.isString }?.content
                val argb = parseThemeHexColor(str)
                    ?: throw IllegalArgumentException("$path.$k must be #RRGGBB or #AARRGGBB")
                map[k] = argb
            }
            return KiyoriThemeColorOverrides(map)
        }

        private fun parsePalette(el: JsonElement?): KiyoriThemePaletteSpec {
            if (el == null || el is JsonNull) return KiyoriThemePaletteSpec()
            val obj = el as? JsonObject ?: throw IllegalArgumentException("palette must be object")
            val allowed = setOf("seed", "seedDark", "tintHue", "tintChroma", "glowOpacity", "light", "dark")
            for (k in obj.keys) require(k in allowed) { "palette.$k unsupported" }
            val seed = obj["seed"]?.let { v ->
                if (v is JsonNull) null else parseThemeHexColor((v as? JsonPrimitive)?.content)
                    ?: throw IllegalArgumentException("palette.seed invalid hex color")
            } ?: 0xFF256DB0.toInt()
            val seedDark = obj["seedDark"]?.let { v ->
                if (v is JsonNull) null else parseThemeHexColor((v as? JsonPrimitive)?.content)
                    ?: throw IllegalArgumentException("palette.seedDark invalid hex color")
            }
            val tintHue = obj.doubleInRange("tintHue", 0.0, 360.0)
            val tintChroma = obj.doubleInRange("tintChroma", 0.0, 2.0) ?: 1.0
            val glowOpacity = obj.doubleInRange("glowOpacity", 0.0, 1.0) ?: 1.0
            val light = parseColorOverrides(obj["light"], "palette.light")
            val dark = parseColorOverrides(obj["dark"], "palette.dark")
            return KiyoriThemePaletteSpec(seed, seedDark, tintHue, tintChroma, glowOpacity, light, dark)
        }

        private fun parseSurfaces(el: JsonElement?): KiyoriThemeSurfaceSpec {
            if (el == null || el is JsonNull) return KiyoriThemeSurfaceSpec()
            val obj = el as? JsonObject ?: throw IllegalArgumentException("surfaces must be object")
            val allowed = setOf(
                "preset", "chromeBlur", "sheetBlur", "cardOpacity", "pillOpacity", "hairlineWidth",
                "rimOpacity", "shadowOpacity", "backdropImage", "backdropOpacity", "backdropRepeat",
                "backdropAlign", "backdropBlur", "backdropAnimate", "pattern", "patternOpacity",
                "patternScale", "glowLayout", "backdropGradient",
            )
            for (k in obj.keys) require(k in allowed) { "surfaces.$k unsupported" }
            val presetRaw = (obj["preset"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val preset = if (presetRaw == null) KiyoriThemeSurfacePreset.GLASS else {
                KiyoriThemeSurfacePreset.parseOrNull(presetRaw)
                    ?: throw IllegalArgumentException("surfaces.preset invalid: $presetRaw")
            }
            val patternRaw = (obj["pattern"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val pattern = if (patternRaw == null) KiyoriBackdropPattern.NONE else {
                KiyoriBackdropPattern.parseOrNull(patternRaw)
                    ?: throw IllegalArgumentException("surfaces.pattern invalid: $patternRaw")
            }
            val glowRaw = (obj["glowLayout"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val glowLayout = if (glowRaw == null) KiyoriGlowLayout.CORNERS else {
                KiyoriGlowLayout.parseOrNull(glowRaw)
                    ?: throw IllegalArgumentException("surfaces.glowLayout invalid: $glowRaw")
            }
            val gradRaw = (obj["backdropGradient"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val gradient = if (gradRaw == null) KiyoriBackdropGradient.VERTICAL else {
                KiyoriBackdropGradient.parseOrNull(gradRaw)
                    ?: throw IllegalArgumentException("surfaces.backdropGradient invalid: $gradRaw")
            }
            val backdropImg = (obj["backdropImage"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.also {
                require(isSafeAssetName(it, ALLOWED_IMAGE_EXTENSIONS)) { "surfaces.backdropImage invalid filename: $it" }
            }
            val align = (obj["backdropAlign"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "center"
            require(align in setOf("center", "top", "bottom")) { "surfaces.backdropAlign invalid: $align" }

            return KiyoriThemeSurfaceSpec(
                preset = preset,
                chromeBlur = obj.doubleInRange("chromeBlur", 0.0, 40.0),
                sheetBlur = obj.doubleInRange("sheetBlur", 0.0, 40.0),
                cardOpacity = obj.doubleInRange("cardOpacity", 0.0, 1.0),
                pillOpacity = obj.doubleInRange("pillOpacity", 0.0, 1.0),
                hairlineWidth = obj.doubleInRange("hairlineWidth", 0.0, 3.0),
                rimOpacity = obj.doubleInRange("rimOpacity", 0.0, 1.0),
                shadowOpacity = obj.doubleInRange("shadowOpacity", 0.0, 1.0),
                backdropImage = backdropImg,
                backdropOpacity = obj.doubleInRange("backdropOpacity", 0.0, 1.0) ?: 0.18,
                backdropRepeat = (obj["backdropRepeat"] as? JsonPrimitive)?.booleanOrNull ?: false,
                backdropAlign = align,
                backdropBlur = obj.doubleInRange("backdropBlur", 0.0, 40.0) ?: 0.0,
                backdropAnimate = (obj["backdropAnimate"] as? JsonPrimitive)?.booleanOrNull ?: true,
                pattern = pattern,
                patternOpacity = obj.doubleInRange("patternOpacity", 0.0, 1.0) ?: 0.06,
                patternScale = obj.doubleInRange("patternScale", 0.5, 3.0) ?: 1.0,
                glowLayout = glowLayout,
                backdropGradient = gradient,
            )
        }

        private fun parseTypography(el: JsonElement?): KiyoriThemeTypographySpec {
            if (el == null || el is JsonNull) return KiyoriThemeTypographySpec()
            val obj = el as? JsonObject ?: throw IllegalArgumentException("typography must be object")
            val allowed = setOf(
                "uiFont", "readingFont", "headingFont", "codeFont", "readingScale", "readingLineHeight",
                "readingLetterSpacing", "headingScale", "headingLetterSpacing", "headingWeight", "codeScale",
            )
            for (k in obj.keys) require(k in allowed) { "typography.$k unsupported" }
            fun font(key: String, defaultVal: String): String {
                val v = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return defaultVal
                require(v in BUILTIN_FONT_ROLES || isSafeAssetName(v, ALLOWED_FONT_EXTENSIONS)) {
                    "typography.$key invalid font: $v"
                }
                return v
            }
            val headingWeight = (obj["headingWeight"] as? JsonPrimitive)?.intOrNull?.also {
                require(it in 300..900 && it % 100 == 0) { "typography.headingWeight must be 300..900 step 100" }
            }
            return KiyoriThemeTypographySpec(
                uiFont = font("uiFont", "system"),
                readingFont = font("readingFont", "system"),
                headingFont = font("headingFont", "system"),
                codeFont = font("codeFont", "JetBrainsMono"),
                readingScale = obj.doubleInRange("readingScale", 0.85, 1.25) ?: 1.0,
                readingLineHeight = obj.doubleInRange("readingLineHeight", 1.2, 2.0) ?: 1.55,
                readingLetterSpacing = obj.doubleInRange("readingLetterSpacing", -0.5, 2.0) ?: 0.0,
                headingScale = obj.doubleInRange("headingScale", 0.85, 1.35) ?: 1.0,
                headingLetterSpacing = obj.doubleInRange("headingLetterSpacing", -1.0, 4.0) ?: 0.0,
                headingWeight = headingWeight,
                codeScale = obj.doubleInRange("codeScale", 0.85, 1.2) ?: 1.0,
            )
        }

        private fun parseShapes(el: JsonElement?): KiyoriThemeShapeSpec {
            if (el == null || el is JsonNull) return KiyoriThemeShapeSpec()
            val obj = el as? JsonObject ?: throw IllegalArgumentException("shapes must be object")
            val allowed = setOf(
                "cornerScale", "cornerStyle", "bubbleCorners", "bubbleRadius", "cardRadius",
                "codeRadius", "composerRadius", "bubblePadH", "bubblePadV", "borderWidth",
                "turnGap", "inTurnGap", "gutter",
            )
            for (k in obj.keys) require(k in allowed) { "shapes.$k unsupported" }
            val styleRaw = (obj["cornerStyle"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val cornerStyle = if (styleRaw == null) KiyoriCornerStyle.SQUIRCLE else {
                KiyoriCornerStyle.parseOrNull(styleRaw) ?: throw IllegalArgumentException("shapes.cornerStyle invalid")
            }
            val bubbleRaw = (obj["bubbleCorners"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val bubbleCorners = if (bubbleRaw == null) KiyoriBubbleCorners.UNIFORM else {
                KiyoriBubbleCorners.parseOrNull(bubbleRaw) ?: throw IllegalArgumentException("shapes.bubbleCorners invalid")
            }
            return KiyoriThemeShapeSpec(
                cornerScale = obj.doubleInRange("cornerScale", 0.0, 1.6) ?: 1.0,
                cornerStyle = cornerStyle,
                bubbleCorners = bubbleCorners,
                bubbleRadius = obj.doubleInRange("bubbleRadius", 0.0, 36.0),
                cardRadius = obj.doubleInRange("cardRadius", 0.0, 36.0),
                codeRadius = obj.doubleInRange("codeRadius", 0.0, 36.0),
                composerRadius = obj.doubleInRange("composerRadius", 0.0, 36.0),
                bubblePadH = obj.doubleInRange("bubblePadH", 10.0, 24.0) ?: 16.0,
                bubblePadV = obj.doubleInRange("bubblePadV", 6.0, 16.0) ?: 8.0,
                borderWidth = obj.doubleInRange("borderWidth", 0.0, 2.5) ?: 0.5,
                turnGap = obj.doubleInRange("turnGap", 12.0, 40.0) ?: 24.0,
                inTurnGap = obj.doubleInRange("inTurnGap", 4.0, 20.0) ?: 8.0,
                gutter = obj.doubleInRange("gutter", 10.0, 28.0) ?: 16.0,
            )
        }

        private fun parseComponents(el: JsonElement?): KiyoriThemeComponentSpec {
            if (el == null || el is JsonNull) return KiyoriThemeComponentSpec()
            val obj = el as? JsonObject ?: throw IllegalArgumentException("components must be object")
            val allowed = setOf(
                "headerStyle", "headerTitleFont", "composerStyle", "composerHint", "sendButtonStyle",
                "sendButtonShape", "userBubbleStyle", "userLabel", "userAvatar", "assistantStyle",
                "assistantLabel", "assistantAvatar", "useReadingFontForReply", "headingStyle",
                "bulletStyle", "turnDivider", "suggestionCardStyle", "codeBlockStyle", "codeHeaderStyle",
            )
            for (k in obj.keys) require(k in allowed) { "components.$k unsupported" }
            fun choice(key: String, defaultVal: String, valid: Set<String>): String {
                val v = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return defaultVal
                require(v in valid) { "components.$key invalid: $v" }
                return v
            }
            val userAvatar = (obj["userAvatar"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.also {
                require(isSafeAssetName(it, ALLOWED_IMAGE_EXTENSIONS)) { "components.userAvatar invalid: $it" }
            }
            val assistantAvatar = (obj["assistantAvatar"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.also {
                require(isSafeAssetName(it, ALLOWED_IMAGE_EXTENSIONS)) { "components.assistantAvatar invalid: $it" }
            }
            return KiyoriThemeComponentSpec(
                headerStyle = choice("headerStyle", "glass", setOf("glass", "ghost", "outlined", "minimal")),
                headerTitleFont = choice("headerTitleFont", "ui", setOf("ui", "heading", "code")),
                composerStyle = choice("composerStyle", "floatingGlass", setOf("floatingGlass", "solidPaper", "outlined")),
                composerHint = parseLocalizedText(obj["composerHint"], "components.composerHint", 30),
                sendButtonStyle = choice("sendButtonStyle", "primary", setOf("primary", "ink", "tonal", "outlined")),
                sendButtonShape = choice("sendButtonShape", "circle", setOf("circle", "squircle", "square")),
                userBubbleStyle = choice("userBubbleStyle", "soft", setOf("soft", "outlined", "accent", "minimal", "gradient")),
                userLabel = parseLocalizedText(obj["userLabel"], "components.userLabel", 16),
                userAvatar = userAvatar,
                assistantStyle = choice("assistantStyle", "plain", setOf("plain", "card", "leftRule", "quote", "glass")),
                assistantLabel = parseLocalizedText(obj["assistantLabel"], "components.assistantLabel", 16),
                assistantAvatar = assistantAvatar,
                useReadingFontForReply = (obj["useReadingFontForReply"] as? JsonPrimitive)?.booleanOrNull ?: false,
                headingStyle = choice("headingStyle", "plain", setOf("plain", "accent", "underline", "marker")),
                bulletStyle = choice("bulletStyle", "dot", setOf("dot", "dash", "diamond", "arrow", "square")),
                turnDivider = choice("turnDivider", "none", setOf("none", "hairline", "dashed", "dots", "fade")),
                suggestionCardStyle = choice("suggestionCardStyle", "glass", setOf("glass", "paper", "outlined", "minimal")),
                codeBlockStyle = choice("codeBlockStyle", "well", setOf("well", "outlined", "card")),
                codeHeaderStyle = choice("codeHeaderStyle", "bar", setOf("bar", "plain")),
            )
        }

        private fun parseEmptyState(el: JsonElement?): KiyoriThemeEmptyStateSpec {
            if (el == null || el is JsonNull) return KiyoriThemeEmptyStateSpec()
            val obj = el as? JsonObject ?: throw IllegalArgumentException("emptyState must be object")
            val allowed = setOf(
                "layout", "heroStyle", "heroImage", "heroGlyph", "heroScale",
                "greeting", "subtitle", "useReadingFontForGreeting", "showConnectedSubtitle", "suggestionsDisplay",
            )
            for (k in obj.keys) require(k in allowed) { "emptyState.$k unsupported" }
            fun choice(key: String, defaultVal: String, valid: Set<String>): String {
                val v = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return defaultVal
                require(v in valid) { "emptyState.$key invalid: $v" }
                return v
            }
            val heroStyle = choice("heroStyle", "badge", setOf("whale", "badge", "customImage", "hidden", "glyph", "seal"))
            val heroImage = (obj["heroImage"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.also {
                require(isSafeAssetName(it, ALLOWED_IMAGE_EXTENSIONS)) { "emptyState.heroImage invalid: $it" }
            }
            val heroGlyph = (obj["heroGlyph"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.also {
                require(it.length in 1..4) { "emptyState.heroGlyph must be 1..4 chars" }
            }
            if (heroStyle == "customImage") require(heroImage != null) { "emptyState.heroImage required for customImage" }
            if (heroStyle == "glyph" || heroStyle == "seal") require(heroGlyph != null) { "emptyState.heroGlyph required" }
            return KiyoriThemeEmptyStateSpec(
                layout = choice("layout", "centered", setOf("centered", "editorial", "compact")),
                heroStyle = heroStyle,
                heroImage = heroImage,
                heroGlyph = heroGlyph,
                heroScale = obj.doubleInRange("heroScale", 0.6, 2.0) ?: 1.0,
                greeting = parseLocalizedText(obj["greeting"], "emptyState.greeting", 40),
                subtitle = parseLocalizedText(obj["subtitle"], "emptyState.subtitle", 60),
                useReadingFontForGreeting = (obj["useReadingFontForGreeting"] as? JsonPrimitive)?.booleanOrNull ?: false,
                showConnectedSubtitle = (obj["showConnectedSubtitle"] as? JsonPrimitive)?.booleanOrNull ?: true,
                suggestionsDisplay = choice("suggestionsDisplay", "expanded", setOf("expanded", "collapsible", "grid")),
            )
        }

        private fun JsonObject.doubleInRange(key: String, minVal: Double, maxVal: Double): Double? {
            val raw = this[key] ?: return null
            if (raw is JsonNull) return null
            val num = (raw as? JsonPrimitive)?.doubleOrNull
                ?: throw IllegalArgumentException("$key must be number")
            require(num.isFinite() && num in minVal..maxVal) { "$key must be in $minVal..$maxVal" }
            return num
        }
    }
}
