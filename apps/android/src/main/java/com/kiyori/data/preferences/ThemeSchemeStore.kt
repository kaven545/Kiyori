package com.kiyori.data.preferences

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.util.UUID

/**
 * 可迁移的外观方案模型（A5）：
 * 仅允许保存与交换视觉样式字段，绝不承载设备本地文件路径、头像/壁纸 URI、自定义字体路径或任何凭据。
 */
@Serializable
data class PortableThemeScheme(
    val id: String,
    val name: String,
    val builtIn: Boolean = false,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val themeMode: String = UserPreferencesManager.THEME_MODE_LIGHT,
    val useSystemTheme: Boolean = false,
    val chatStyle: String = UserPreferencesManager.CHAT_STYLE_CURSOR,
    val inputStyle: String = UserPreferencesManager.INPUT_STYLE_AGENT,
    val chatHeaderTransparent: Boolean = false,
    val chatHeaderOverlayMode: Boolean = false,
    val chatInputTransparent: Boolean = false,
    val chatInputFloating: Boolean = false,
    val bubbleShowAvatar: Boolean = true,
    val bubbleWideLayoutEnabled: Boolean = false,
    val cursorUserBubbleFollowTheme: Boolean = true,
    val cursorUserBubbleColor: Int? = null,
    val bubbleUserBubbleColor: Int? = null,
    val bubbleAiBubbleColor: Int? = null,
    val bubbleUserTextColor: Int? = null,
    val bubbleAiTextColor: Int? = null,
    val bubbleUserFontScale: Float = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
    val bubbleAiFontScale: Float = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
    val bubbleUserShowBubble: Boolean = true,
    val bubbleAiShowBubble: Boolean = true,
    val bubbleUserRoundedCornersEnabled: Boolean = true,
    val bubbleAiRoundedCornersEnabled: Boolean = true,
    val bubbleUserContentPaddingLeft: Float = 12f,
    val bubbleUserContentPaddingRight: Float = 12f,
    val bubbleAiContentPaddingLeft: Float = 12f,
    val bubbleAiContentPaddingRight: Float = 12f,
    val avatarShape: String = UserPreferencesManager.AVATAR_SHAPE_CIRCLE,
    val avatarCornerRadius: Float = 8f,
    val fontScale: Float = 1.0f,
    val showThinkingProcess: Boolean = true,
    val showStatusTags: Boolean = true,
    val showModelProvider: Boolean = false,
    val showModelName: Boolean = false,
    val showRoleName: Boolean = false,
    val showUserName: Boolean = false,
    val showMessageTokenStats: Boolean = false,
    val showMessageTimingStats: Boolean = false,
    val showMessageTimestamp: Boolean = false,
    val showInputProcessingStatus: Boolean = true,
) {
    /** 将所有数值、枚举与文本裁剪到合法、安全的可迁移边界内。 */
    fun sanitized(forceCustom: Boolean = false): PortableThemeScheme {
        val cleanName = name.trim().replace(Regex("[\\p{Cntrl}]"), "").take(MAX_NAME_LENGTH).ifBlank { "Untitled" }
        val cleanId = id.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "").take(48).ifBlank {
            "scheme_${UUID.randomUUID().toString().take(8)}"
        }
        val cleanThemeMode = if (themeMode == UserPreferencesManager.THEME_MODE_DARK) {
            UserPreferencesManager.THEME_MODE_DARK
        } else {
            UserPreferencesManager.THEME_MODE_LIGHT
        }
        val cleanChatStyle = if (chatStyle == UserPreferencesManager.CHAT_STYLE_BUBBLE) {
            UserPreferencesManager.CHAT_STYLE_BUBBLE
        } else {
            UserPreferencesManager.CHAT_STYLE_CURSOR
        }
        val cleanInputStyle = when (inputStyle) {
            UserPreferencesManager.INPUT_STYLE_CLASSIC -> UserPreferencesManager.INPUT_STYLE_CLASSIC
            else -> UserPreferencesManager.INPUT_STYLE_AGENT
        }
        val cleanAvatarShape = if (avatarShape == UserPreferencesManager.AVATAR_SHAPE_SQUARE) {
            UserPreferencesManager.AVATAR_SHAPE_SQUARE
        } else {
            UserPreferencesManager.AVATAR_SHAPE_CIRCLE
        }
        return copy(
            id = cleanId,
            name = cleanName,
            builtIn = if (forceCustom) false else builtIn,
            schemaVersion = CURRENT_SCHEMA_VERSION,
            themeMode = cleanThemeMode,
            chatStyle = cleanChatStyle,
            inputStyle = cleanInputStyle,
            bubbleUserFontScale = bubbleUserFontScale.bounded(
                UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MIN,
                UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MAX,
                UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
            ),
            bubbleAiFontScale = bubbleAiFontScale.bounded(
                UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MIN,
                UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MAX,
                UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
            ),
            bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeft.bounded(4f, 32f, 12f),
            bubbleUserContentPaddingRight = bubbleUserContentPaddingRight.bounded(4f, 32f, 12f),
            bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeft.bounded(4f, 32f, 12f),
            bubbleAiContentPaddingRight = bubbleAiContentPaddingRight.bounded(4f, 32f, 12f),
            avatarShape = cleanAvatarShape,
            avatarCornerRadius = avatarCornerRadius.bounded(0f, 32f, 8f),
            fontScale = fontScale.bounded(0.75f, 1.6f, 1.0f),
        )
    }

    /** 转换为无任何本地路径/资源引用的只读预览快照，供 [ThemeSnapshotPreview] 直接渲染。 */
    fun toPreviewSnapshot(): ThemePreferenceSnapshot {
        val safe = sanitized()
        return ThemePreferenceSnapshot(
            source = "scheme",
            sourceId = safe.id,
            themeMode = safe.themeMode,
            useSystemTheme = safe.useSystemTheme,
            useBackgroundImage = false,
            backgroundImageUri = null,
            backgroundMediaType = UserPreferencesManager.MEDIA_TYPE_IMAGE,
            backgroundImageOpacity = 0f,
            chatHeaderTransparent = safe.chatHeaderTransparent,
            chatHeaderOverlayMode = safe.chatHeaderOverlayMode,
            chatInputTransparent = safe.chatInputTransparent,
            chatInputFloating = safe.chatInputFloating,
            chatInputLiquidGlass = false,
            chatInputWaterGlass = false,
            chatStyle = safe.chatStyle,
            inputStyle = safe.inputStyle,
            bubbleShowAvatar = safe.bubbleShowAvatar,
            bubbleWideLayoutEnabled = safe.bubbleWideLayoutEnabled,
            cursorUserBubbleFollowTheme = safe.cursorUserBubbleFollowTheme,
            cursorUserBubbleColor = safe.cursorUserBubbleColor,
            bubbleUserBubbleColor = safe.bubbleUserBubbleColor,
            bubbleAiBubbleColor = safe.bubbleAiBubbleColor,
            bubbleUserTextColor = safe.bubbleUserTextColor,
            bubbleAiTextColor = safe.bubbleAiTextColor,
            bubbleUserFontScale = safe.bubbleUserFontScale,
            bubbleAiFontScale = safe.bubbleAiFontScale,
            bubbleUserShowBubble = safe.bubbleUserShowBubble,
            bubbleAiShowBubble = safe.bubbleAiShowBubble,
            bubbleUserUseImage = false,
            bubbleAiUseImage = false,
            bubbleUserImageUri = null,
            bubbleAiImageUri = null,
            bubbleImageRenderMode = UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_TILED_NINE_SLICE,
            bubbleUserRoundedCornersEnabled = safe.bubbleUserRoundedCornersEnabled,
            bubbleAiRoundedCornersEnabled = safe.bubbleAiRoundedCornersEnabled,
            bubbleUserContentPaddingLeft = safe.bubbleUserContentPaddingLeft,
            bubbleUserContentPaddingRight = safe.bubbleUserContentPaddingRight,
            bubbleAiContentPaddingLeft = safe.bubbleAiContentPaddingLeft,
            bubbleAiContentPaddingRight = safe.bubbleAiContentPaddingRight,
            customUserAvatarUri = null,
            customAiAvatarUri = null,
            avatarShape = safe.avatarShape,
            avatarCornerRadius = safe.avatarCornerRadius,
            fontType = UserPreferencesManager.FONT_TYPE_SYSTEM,
            systemFontName = UserPreferencesManager.SYSTEM_FONT_DEFAULT,
            customFontPath = null,
            fontScale = safe.fontScale,
            showThinkingProcess = safe.showThinkingProcess,
            showStatusTags = safe.showStatusTags,
            showModelProvider = safe.showModelProvider,
            showModelName = safe.showModelName,
            showRoleName = safe.showRoleName,
            showUserName = safe.showUserName,
            showMessageTokenStats = safe.showMessageTokenStats,
            showMessageTimingStats = safe.showMessageTimingStats,
            showMessageTimestamp = safe.showMessageTimestamp,
            showInputProcessingStatus = safe.showInputProcessingStatus,
        )
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
        const val MAX_CUSTOM_SCHEMES: Int = 24
        const val MAX_NAME_LENGTH: Int = 40
        const val MAX_IMPORT_JSON_CHARS: Int = 32_768

        fun fromSnapshot(
            snapshot: ThemePreferenceSnapshot,
            name: String,
            id: String = "custom_${UUID.randomUUID().toString().take(8)}",
        ): PortableThemeScheme = PortableThemeScheme(
            id = id,
            name = name,
            builtIn = false,
            themeMode = snapshot.themeMode,
            useSystemTheme = snapshot.useSystemTheme,
            chatStyle = snapshot.chatStyle,
            inputStyle = snapshot.inputStyle,
            chatHeaderTransparent = snapshot.chatHeaderTransparent,
            chatHeaderOverlayMode = snapshot.chatHeaderOverlayMode,
            chatInputTransparent = snapshot.chatInputTransparent,
            chatInputFloating = snapshot.chatInputFloating,
            bubbleShowAvatar = snapshot.bubbleShowAvatar,
            bubbleWideLayoutEnabled = snapshot.bubbleWideLayoutEnabled,
            cursorUserBubbleFollowTheme = snapshot.cursorUserBubbleFollowTheme,
            cursorUserBubbleColor = snapshot.cursorUserBubbleColor,
            bubbleUserBubbleColor = snapshot.bubbleUserBubbleColor,
            bubbleAiBubbleColor = snapshot.bubbleAiBubbleColor,
            bubbleUserTextColor = snapshot.bubbleUserTextColor,
            bubbleAiTextColor = snapshot.bubbleAiTextColor,
            bubbleUserFontScale = snapshot.bubbleUserFontScale,
            bubbleAiFontScale = snapshot.bubbleAiFontScale,
            bubbleUserShowBubble = snapshot.bubbleUserShowBubble,
            bubbleAiShowBubble = snapshot.bubbleAiShowBubble,
            bubbleUserRoundedCornersEnabled = snapshot.bubbleUserRoundedCornersEnabled,
            bubbleAiRoundedCornersEnabled = snapshot.bubbleAiRoundedCornersEnabled,
            bubbleUserContentPaddingLeft = snapshot.bubbleUserContentPaddingLeft,
            bubbleUserContentPaddingRight = snapshot.bubbleUserContentPaddingRight,
            bubbleAiContentPaddingLeft = snapshot.bubbleAiContentPaddingLeft,
            bubbleAiContentPaddingRight = snapshot.bubbleAiContentPaddingRight,
            avatarShape = snapshot.avatarShape,
            avatarCornerRadius = snapshot.avatarCornerRadius,
            fontScale = snapshot.fontScale,
            showThinkingProcess = snapshot.showThinkingProcess,
            showStatusTags = snapshot.showStatusTags,
            showModelProvider = snapshot.showModelProvider,
            showModelName = snapshot.showModelName,
            showRoleName = snapshot.showRoleName,
            showUserName = snapshot.showUserName,
            showMessageTokenStats = snapshot.showMessageTokenStats,
            showMessageTimingStats = snapshot.showMessageTimingStats,
            showMessageTimestamp = snapshot.showMessageTimestamp,
            showInputProcessingStatus = snapshot.showInputProcessingStatus,
        ).sanitized(forceCustom = true)

        private fun Float.bounded(min: Float, max: Float, default: Float): Float =
            if (isFinite()) coerceIn(min, max) else default
    }
}

sealed interface ThemeSchemeImportResult {
    data class Success(val scheme: PortableThemeScheme) : ThemeSchemeImportResult
    data class Invalid(val reason: String) : ThemeSchemeImportResult
}

object ThemeSchemeCatalog {
    const val PRESET_DAYLIGHT_ID = "builtin_daylight"
    const val PRESET_MIDNIGHT_ID = "builtin_midnight"
    const val PRESET_WARM_PAPER_ID = "builtin_warm_paper"
    const val PRESET_AURORA_ID = "builtin_aurora"

    /** 内置 4 套风格迥异的精选外观方案（纯样式字段，安全可预览）。 */
    val builtInSchemes: List<PortableThemeScheme> = listOf(
        PortableThemeScheme(
            id = PRESET_DAYLIGHT_ID,
            name = "Clear Daylight",
            builtIn = true,
            themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
            useSystemTheme = false,
            chatStyle = UserPreferencesManager.CHAT_STYLE_CURSOR,
            cursorUserBubbleFollowTheme = true,
            bubbleShowAvatar = true,
            bubbleWideLayoutEnabled = false,
            showThinkingProcess = true,
            showStatusTags = true,
        ),
        PortableThemeScheme(
            id = PRESET_MIDNIGHT_ID,
            name = "Deep Midnight",
            builtIn = true,
            themeMode = UserPreferencesManager.THEME_MODE_DARK,
            useSystemTheme = false,
            chatStyle = UserPreferencesManager.CHAT_STYLE_BUBBLE,
            bubbleShowAvatar = true,
            bubbleWideLayoutEnabled = false,
            bubbleUserBubbleColor = 0xFF254B7C.toInt(),
            bubbleUserTextColor = 0xFFF3F7FF.toInt(),
            bubbleAiBubbleColor = 0xFF1F2430.toInt(),
            bubbleAiTextColor = 0xFFE6EAF2.toInt(),
            bubbleUserRoundedCornersEnabled = true,
            bubbleAiRoundedCornersEnabled = true,
            bubbleUserContentPaddingLeft = 14f,
            bubbleUserContentPaddingRight = 14f,
            bubbleAiContentPaddingLeft = 14f,
            bubbleAiContentPaddingRight = 14f,
            showThinkingProcess = true,
            showStatusTags = true,
        ),
        PortableThemeScheme(
            id = PRESET_WARM_PAPER_ID,
            name = "Warm Paper",
            builtIn = true,
            themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
            useSystemTheme = false,
            chatStyle = UserPreferencesManager.CHAT_STYLE_BUBBLE,
            bubbleShowAvatar = true,
            bubbleWideLayoutEnabled = false,
            bubbleUserBubbleColor = 0xFF4A6FA5.toInt(),
            bubbleUserTextColor = 0xFFFFFFFF.toInt(),
            bubbleAiBubbleColor = 0xFFF7F2E7.toInt(),
            bubbleAiTextColor = 0xFF2E2A25.toInt(),
            bubbleUserFontScale = 1.04f,
            bubbleAiFontScale = 1.04f,
            bubbleUserContentPaddingLeft = 16f,
            bubbleUserContentPaddingRight = 16f,
            bubbleAiContentPaddingLeft = 16f,
            bubbleAiContentPaddingRight = 16f,
            avatarShape = UserPreferencesManager.AVATAR_SHAPE_SQUARE,
            avatarCornerRadius = 10f,
            showRoleName = true,
            showUserName = false,
        ),
        PortableThemeScheme(
            id = PRESET_AURORA_ID,
            name = "Aurora Compact",
            builtIn = true,
            themeMode = UserPreferencesManager.THEME_MODE_DARK,
            useSystemTheme = true,
            chatStyle = UserPreferencesManager.CHAT_STYLE_BUBBLE,
            bubbleShowAvatar = true,
            bubbleWideLayoutEnabled = true,
            bubbleUserRoundedCornersEnabled = true,
            bubbleAiRoundedCornersEnabled = true,
            bubbleUserContentPaddingLeft = 12f,
            bubbleUserContentPaddingRight = 12f,
            bubbleAiContentPaddingLeft = 12f,
            bubbleAiContentPaddingRight = 12f,
            showModelName = true,
            showMessageTokenStats = true,
            showMessageTimingStats = true,
        ),
    )

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    private val storageJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val forbiddenExactKeys = setOf(
        "backgroundimageuri",
        "customuseravataruri",
        "customaiavataruri",
        "bubbleuserimageuri",
        "bubbleaiimageuri",
        "customfontpath",
        "bubbleusercustomfontpath",
        "bubbleaicustomfontpath",
        "apikey",
        "api_key",
        "token",
        "accesstoken",
        "secret",
        "password",
        "cookie",
        "credential",
    )

    private val forbiddenValuePrefixes = listOf(
        "file://",
        "content://",
        "/storage/",
        "/data/",
        "/sdcard/",
        "http://",
        "https://",
    )

    /** 导出单套可迁移样式方案为格式化 JSON（始终剔除任何设备路径与敏感信息）。 */
    fun encodePortableJson(scheme: PortableThemeScheme): String =
        prettyJson.encodeToString(scheme.sanitized(forceCustom = true))

    /** 严格校验并解析外部导入的 JSON：拒绝超长文本、未知非样式键、路径/URI 引用与非法版本号。 */
    fun decodePortableJson(raw: String): ThemeSchemeImportResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ThemeSchemeImportResult.Invalid("empty")
        if (trimmed.length > PortableThemeScheme.MAX_IMPORT_JSON_CHARS) {
            return ThemeSchemeImportResult.Invalid("oversized")
        }
        val root = try {
            prettyJson.parseToJsonElement(trimmed)
        } catch (_: Exception) {
            return ThemeSchemeImportResult.Invalid("malformed_json")
        }
        val obj = root as? JsonObject ?: return ThemeSchemeImportResult.Invalid("not_object")
        if (containsForbiddenContent(obj)) {
            return ThemeSchemeImportResult.Invalid("forbidden_path_or_secret")
        }
        val parsed = try {
            prettyJson.decodeFromJsonElement(PortableThemeScheme.serializer(), obj)
        } catch (_: Exception) {
            return ThemeSchemeImportResult.Invalid("schema_mismatch")
        }
        if (parsed.schemaVersion != PortableThemeScheme.CURRENT_SCHEMA_VERSION) {
            return ThemeSchemeImportResult.Invalid("unsupported_version")
        }
        return ThemeSchemeImportResult.Success(
            parsed.copy(
                id = "import_${UUID.randomUUID().toString().take(8)}",
                builtIn = false,
            ).sanitized(forceCustom = true),
        )
    }

    /** 序列化持久化的自定义方案列表（自动裁剪至上限并去重）。 */
    fun encodeStoredSchemes(schemes: List<PortableThemeScheme>): String {
        val bounded = schemes
            .filterNot { it.builtIn }
            .distinctBy { it.id }
            .take(PortableThemeScheme.MAX_CUSTOM_SCHEMES)
            .map { it.sanitized(forceCustom = true) }
        return storageJson.encodeToString(bounded)
    }

    /** 反序列化持久化的自定义方案列表，损坏时安全退回空列表。 */
    fun decodeStoredSchemes(raw: String?): List<PortableThemeScheme> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            storageJson.decodeFromString<List<PortableThemeScheme>>(raw)
                .filterNot { it.builtIn }
                .distinctBy { it.id }
                .take(PortableThemeScheme.MAX_CUSTOM_SCHEMES)
                .map { it.sanitized(forceCustom = true) }
        }.getOrDefault(emptyList())
    }

    private fun containsForbiddenContent(element: JsonElement): Boolean = when (element) {
        is JsonObject -> element.entries.any { (key, value) ->
            val lowerKey = key.lowercase()
            lowerKey in forbiddenExactKeys || containsForbiddenContent(value)
        }
        is JsonPrimitive -> {
            if (!element.isString) false
            else {
                val lower = element.content.trim().lowercase()
                forbiddenValuePrefixes.any { lower.contains(it) }
            }
        }
        else -> true
    }
}
