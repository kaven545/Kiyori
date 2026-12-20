package com.kiyori.feature.settings

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.applyFontFamilyAndScaleToTypography
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAndBackupSettingsContractTest {
    private fun repositoryFile(relativePath: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) return candidate
            dir = dir.parentFile ?: return candidate
        }
        return File(relativePath)
    }

    @Test
    fun `applyFontFamilyAndScaleToTypography scales and clamps within safe range`() {
        val base = Typography()
        val baseBodySize = base.bodyLarge.fontSize.value

        val scaled = applyFontFamilyAndScaleToTypography(base, FontFamily.Serif, 1.25f)
        assertEquals(baseBodySize * 1.25f, scaled.bodyLarge.fontSize.value, 0.01f)
        assertEquals(FontFamily.Serif, scaled.bodyLarge.fontFamily)

        val clampedLow = applyFontFamilyAndScaleToTypography(base, null, 0.2f)
        assertEquals(baseBodySize * 0.75f, clampedLow.bodyLarge.fontSize.value, 0.01f)

        val clampedHigh = applyFontFamilyAndScaleToTypography(base, null, 4.0f)
        assertEquals(baseBodySize * 1.6f, clampedHigh.bodyLarge.fontSize.value, 0.01f)

        val identity = applyFontFamilyAndScaleToTypography(base, null, 1.0f)
        assertEquals(baseBodySize, identity.bodyLarge.fontSize.value, 0.001f)
    }

    @Test
    fun `theme preference snapshot exposes font scale and borderless bubble defaults`() {
        assertEquals(1.0f, UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT, 0.0001f)
        assertEquals(0.75f, UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MIN, 0.0001f)
        assertEquals(1.6f, UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MAX, 0.0001f)

        val snapshotSource =
            repositoryFile("apps/android/src/main/java/com/kiyori/data/preferences/ThemePreferenceSnapshot.kt")
                .readText()
        assertTrue(snapshotSource.contains("val bubbleUserFontScale: Float = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT"))
        assertTrue(snapshotSource.contains("val bubbleAiFontScale: Float = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT"))
        assertTrue(snapshotSource.contains("val bubbleUserShowBubble: Boolean = true"))
        assertTrue(snapshotSource.contains("val bubbleAiShowBubble: Boolean = true"))

        val prefsSource =
            repositoryFile("apps/android/src/main/java/com/kiyori/data/preferences/UserPreferencesManager.kt")
                .readText()
        assertTrue(prefsSource.contains("BUBBLE_USER_FONT_SCALE"))
        assertTrue(prefsSource.contains("BUBBLE_AI_FONT_SCALE"))
        assertTrue(prefsSource.contains("BUBBLE_USER_SHOW_BUBBLE"))
        assertTrue(prefsSource.contains("BUBBLE_AI_SHOW_BUBBLE"))
        assertTrue(prefsSource.contains("suspend fun clearThemeColors("))
    }

    @Test
    fun `chat renderers and settings preview wire per-side font scale and borderless bubble toggles`() {
        val bubbleUser =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/chat/components/style/bubble/BubbleUserMessageComposable.kt")
                .readText()
        assertTrue(bubbleUser.contains("bubbleUserFontScale"))
        assertTrue(bubbleUser.contains("bubbleUserShowBubble"))

        val bubbleAi =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/chat/components/style/bubble/BubbleAiMessageComposable.kt")
                .readText()
        assertTrue(bubbleAi.contains("displayConfig.aiTypography"))
        assertTrue(bubbleAi.contains("bubbleAiShowBubble"))

        val cursorUser =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/chat/components/style/cursor/UserMessageComposable.kt")
                .readText()
        assertTrue(cursorUser.contains("bubbleUserFontScale"))
        assertTrue(cursorUser.contains("bubbleUserShowBubble"))

        val cursorAi =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/chat/components/style/cursor/AiMessageComposable.kt")
                .readText()
        assertTrue(cursorAi.contains("displayConfig.aiTypography"))

        val themeTabs =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/settings/screens/theme/ThemeSettingsTabs.kt")
                .readText()
        assertTrue(themeTabs.contains("chatTabContent"))

        val themeChatTab =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/settings/screens/theme/ThemeSettingsChatTab.kt")
                .readText()
        assertTrue(themeChatTab.contains("StickyChatStylePreviewCard"))
    }

    @Test
    fun `layout adjustment and backup UI follow Kiyori design system and IO safety contracts`() {
        val layoutScreen =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/settings/screens/LayoutAdjustmentSettingsScreen.kt")
                .readText()
        assertTrue(layoutScreen.contains("PinnedLayoutLivePreviewCard"))
        assertTrue(layoutScreen.contains("LocalAiMarkdownTextLayoutSettings"))
        assertFalse(Regex("\\d+\\.sp\\b").containsMatchIn(layoutScreen))

        val backupCards =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/settings/components/BackupCards.kt")
                .readText()
        val backupDialogs =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/settings/components/BackupDialogs.kt")
                .readText()
        listOf("📁", "💡", "⚠️", "🔑", "🌐", "⚙️", "🔧", "📋").forEach { emoji ->
            assertFalse("BackupCards should not contain raw emoji $emoji", backupCards.contains(emoji))
            assertFalse("BackupDialogs should not contain raw emoji $emoji", backupDialogs.contains(emoji))
        }

        val backupScreen =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/settings/screens/ChatBackupSettingsScreen.kt")
                .readText()
        assertTrue(backupScreen.contains("BackHandler(enabled = isCriticalOperationRunning)"))
        assertTrue(backupScreen.contains("BackupSettingsTabBar"))
        assertTrue(backupScreen.contains("scanBackupDirectoryStats"))

        val backupHelpers =
            repositoryFile("apps/android/src/main/java/com/kiyori/feature/settings/screens/backup/BackupSettingsHelpers.kt")
                .readText()
        assertTrue(backupHelpers.contains("withContext(Dispatchers.IO)"))
        assertTrue(backupHelpers.contains("mkdirs()"))
    }
}
