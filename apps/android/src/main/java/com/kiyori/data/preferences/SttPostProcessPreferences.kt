package com.kiyori.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kiyori.runtime.api.speech.SttTranscriptPostProcessor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sttPostProcessDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "stt_post_process_preferences")

/**
 * STT 识别结果后处理偏好唯一所有者（热词表、短句去句号、中英空格）。
 */
class SttPostProcessPreferences(context: Context) {
    private val dataStore = context.applicationContext.sttPostProcessDataStore

    companion object {
        private val KEY_ENABLED = booleanPreferencesKey("stt_post_process_enabled")
        private val KEY_TRIM_SHORT_PERIOD = booleanPreferencesKey("stt_trim_short_period")
        private val KEY_CJK_LATIN_SPACING = booleanPreferencesKey("stt_cjk_latin_spacing")
        private val KEY_HOTWORDS_RAW = stringPreferencesKey("stt_hotwords_raw")
    }

    val optionsFlow: Flow<SttTranscriptPostProcessor.Options> =
        dataStore.data.map { prefs ->
            SttTranscriptPostProcessor.Options(
                enabled = prefs[KEY_ENABLED] ?: true,
                trimShortTrailingPeriod = prefs[KEY_TRIM_SHORT_PERIOD] ?: true,
                normalizeCjkLatinSpacing = prefs[KEY_CJK_LATIN_SPACING] ?: false,
                hotwordsRaw = prefs[KEY_HOTWORDS_RAW].orEmpty(),
            )
        }

    suspend fun saveEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLED] = enabled }
    }

    suspend fun saveTrimShortTrailingPeriod(enabled: Boolean) {
        dataStore.edit { it[KEY_TRIM_SHORT_PERIOD] = enabled }
    }

    suspend fun saveNormalizeCjkLatinSpacing(enabled: Boolean) {
        dataStore.edit { it[KEY_CJK_LATIN_SPACING] = enabled }
    }

    suspend fun saveHotwordsRaw(raw: String) {
        dataStore.edit { it[KEY_HOTWORDS_RAW] = raw }
    }
}
