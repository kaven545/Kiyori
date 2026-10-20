package com.kiyori.data.preferences

import androidx.datastore.preferences.core.*
import org.junit.Assert.*
import org.junit.Test

class CharacterCardDefaultsMigrationTest {
    private val voice = stringPreferencesKey("character_card_default_character_other_content_voice")
    private val updated = longPreferencesKey("character_card_default_character_updated_at")
    private fun legacy(language: String) = requireNotNull(javaClass.classLoader?.getResourceAsStream(
        "character/legacy-default-voice-$language.txt")).bufferedReader().use { it.readText().trim() }

    @Test fun bothBundledLanguagesUpgradeOnceWithoutResettingOtherFields() {
        for (language in listOf("zh", "en")) {
            val customPrompt = stringPreferencesKey("character_card_default_character_advanced_custom_prompt")
            val model = stringPreferencesKey("character_card_default_character_chat_model_config_id")
            val preferences = mutablePreferencesOf(voice to legacy(language), customPrompt to "我的补充", model to "my-model", updated to 10L)
            assertTrue(migrateBundledDefaultVoice(preferences, "Kiyori AI assistant", 20L))
            assertEquals("Kiyori AI assistant", preferences[voice])
            assertEquals("我的补充", preferences[customPrompt]); assertEquals("my-model", preferences[model])
            assertEquals(20L, preferences[updated])
            assertFalse(migrateBundledDefaultVoice(preferences, "later", 30L))
            assertEquals(20L, preferences[updated])
        }
    }

    @Test fun customEmptyMissingAndNonDefaultCardsArePreserved() {
        for (text in listOf("", "自定义设定", legacy("zh") + "\n我的补充", legacy("en").replace("Kiyori", "My assistant"))) {
            val preferences = mutablePreferencesOf(voice to text, updated to 10L)
            assertFalse(migrateBundledDefaultVoice(preferences, "replacement", 20L))
            assertEquals(text, preferences[voice]); assertEquals(10L, preferences[updated])
        }
        val other = stringPreferencesKey("character_card_user_card_other_content_voice")
        val preferences = mutablePreferencesOf(other to legacy("zh"))
        assertFalse(migrateBundledDefaultVoice(preferences, "replacement", 20L))
        assertEquals(legacy("zh"), preferences[other]); assertNull(preferences[voice])
    }

    @Test fun windowsNewlinesDoNotPreventBundledTextUpgrade() {
        val preferences = mutablePreferencesOf(voice to legacy("en").replace("\n", "\r\n"))
        assertTrue(migrateBundledDefaultVoice(preferences, "replacement", 20L))
    }
}
