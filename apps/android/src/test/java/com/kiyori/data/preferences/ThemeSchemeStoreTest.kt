package com.kiyori.data.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSchemeStoreTest {
    @Test
    fun `portable json round-trips style fields and strips builtIn flag`() {
        val original = ThemeSchemeCatalog.builtInSchemes.first { it.id == ThemeSchemeCatalog.PRESET_MIDNIGHT_ID }
        val encoded = ThemeSchemeCatalog.encodePortableJson(original)
        val result = ThemeSchemeCatalog.decodePortableJson(encoded)
        assertTrue(result is ThemeSchemeImportResult.Success)
        val imported = (result as ThemeSchemeImportResult.Success).scheme
        assertFalse(imported.builtIn)
        assertEquals(original.themeMode, imported.themeMode)
        assertEquals(original.chatStyle, imported.chatStyle)
        assertEquals(original.bubbleUserBubbleColor, imported.bubbleUserBubbleColor)
        assertEquals(original.bubbleAiBubbleColor, imported.bubbleAiBubbleColor)
        assertEquals(original.bubbleUserContentPaddingLeft, imported.bubbleUserContentPaddingLeft, 0.001f)
    }

    @Test
    fun `import rejects device paths, uris, credentials and oversized payloads`() {
        val forbiddenPayloads = listOf(
            """{"id":"x","name":"Bad","backgroundImageUri":"content://media/external/images/1"}""",
            """{"id":"x","name":"Bad","customFontPath":"/storage/emulated/0/font.ttf"}""",
            """{"id":"x","name":"Bad","apiKey":"sk-secret"}""",
            """{"id":"x","name":"file:///data/user/0/com.kiyori/files/bg.png"}""",
            """{"id":"x","name":"https://evil.example/a.png"}""",
            """{"id":"x","name":"Future","schemaVersion":99}""",
            " ".repeat(10),
            "{" + "\"a\":1,".repeat(6000) + "}",
        )
        forbiddenPayloads.forEach { payload ->
            val result = ThemeSchemeCatalog.decodePortableJson(payload)
            assertTrue("Expected Invalid for payload: ${payload.take(64)}", result is ThemeSchemeImportResult.Invalid)
        }
    }

    @Test
    fun `sanitized clamps out-of-range numeric fields and enforces known enum values`() {
        val dirty = PortableThemeScheme(
            id = " custom id!@# ",
            name = "  My\nTheme\t ",
            builtIn = true,
            themeMode = "neon",
            chatStyle = "unknown",
            avatarShape = "triangle",
            fontScale = Float.NaN,
            bubbleUserFontScale = 9.9f,
            bubbleAiFontScale = 0.1f,
            bubbleUserContentPaddingLeft = -50f,
            bubbleAiContentPaddingRight = 999f,
            avatarCornerRadius = Float.POSITIVE_INFINITY,
        ).sanitized(forceCustom = true)

        assertFalse(dirty.builtIn)
        assertEquals("MyTheme", dirty.name)
        assertEquals(UserPreferencesManager.THEME_MODE_LIGHT, dirty.themeMode)
        assertEquals(UserPreferencesManager.CHAT_STYLE_CURSOR, dirty.chatStyle)
        assertEquals(UserPreferencesManager.AVATAR_SHAPE_CIRCLE, dirty.avatarShape)
        assertEquals(1.0f, dirty.fontScale, 0.001f)
        assertEquals(UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MAX, dirty.bubbleUserFontScale, 0.001f)
        assertEquals(UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MIN, dirty.bubbleAiFontScale, 0.001f)
        assertEquals(4f, dirty.bubbleUserContentPaddingLeft, 0.001f)
        assertEquals(32f, dirty.bubbleAiContentPaddingRight, 0.001f)
        assertEquals(8f, dirty.avatarCornerRadius, 0.001f)
    }

    @Test
    fun `stored custom schemes are bounded, deduplicated and never leak built-ins`() {
        val many = (1..35).map { idx ->
            PortableThemeScheme(id = "custom_$idx", name = "Scheme $idx", builtIn = false)
        } + ThemeSchemeCatalog.builtInSchemes + PortableThemeScheme(id = "custom_1", name = "Duplicate")
        val raw = ThemeSchemeCatalog.encodeStoredSchemes(many)
        val restored = ThemeSchemeCatalog.decodeStoredSchemes(raw)
        assertEquals(PortableThemeScheme.MAX_CUSTOM_SCHEMES, restored.size)
        assertTrue(restored.none { it.builtIn })
        assertEquals(restored.size, restored.map { it.id }.distinct().size)
        assertTrue(ThemeSchemeCatalog.decodeStoredSchemes("corrupted json {{{").isEmpty())
    }

    @Test
    fun `preview snapshot never carries local media or custom font paths`() {
        ThemeSchemeCatalog.builtInSchemes.forEach { preset ->
            val snapshot = preset.toPreviewSnapshot()
            assertFalse(snapshot.useBackgroundImage)
            assertNull(snapshot.backgroundImageUri)
            assertNull(snapshot.customUserAvatarUri)
            assertNull(snapshot.customAiAvatarUri)
            assertNull(snapshot.bubbleUserImageUri)
            assertNull(snapshot.bubbleAiImageUri)
            assertNull(snapshot.customFontPath)
        }
        assertEquals(
            ThemeSchemeCatalog.builtInSchemes.size,
            ThemeSchemeCatalog.builtInSchemes.map { it.id }.distinct().size,
        )
    }
}
