package com.kiyori.data.preferences

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.security.MessageDigest

private val bundledLegacyVoiceDigests = setOf(
    "3fedf3b703e6fc93ec8d87d91ba37b4f07c7d8c7d42d8ac48fd91ac990a483e8",
    "281a79494ec6ad0b0d22f7b8ef82a880c7381820bd0a98d4bdfb79b05c614d52",
)

/** 只更新精确匹配旧中英文内置文本的默认角色字段；不能用关键词猜测并覆盖用户设定。 */
internal fun migrateBundledDefaultVoice(preferences: MutablePreferences, replacement: String, now: Long): Boolean {
    val id = CharacterCardManager.DEFAULT_CHARACTER_CARD_ID
    val key = stringPreferencesKey("character_card_${id}_other_content_voice")
    val current = preferences[key] ?: return false
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(current.replace("\r\n", "\n").trim().toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    if (digest !in bundledLegacyVoiceDigests) return false
    preferences[key] = replacement
    preferences[longPreferencesKey("character_card_${id}_updated_at")] = now
    return true
}
