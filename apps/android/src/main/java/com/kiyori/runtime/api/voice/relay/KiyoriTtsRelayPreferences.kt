package com.kiyori.runtime.api.voice.relay

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.kiyoriTtsRelayDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kiyori_tts_relay",
)

data class KiyoriTtsRelayConfig(
    val systemTtsEnabled: Boolean = true,
    val httpServerEnabled: Boolean = false,
    val httpPort: Int = DEFAULT_HTTP_PORT,
    val httpAccessToken: String = "",
    /** 空字符串表示跟随 Kiyori 当前活动语音配置；非空则固定使用指定配置 ID。 */
    val relayProfileId: String = "",
    val defaultFormat: String = FORMAT_WAV,
) {
    companion object {
        const val DEFAULT_HTTP_PORT = 18765
        const val MIN_HTTP_PORT = 1024
        const val MAX_HTTP_PORT = 65535
        const val FORMAT_WAV = "wav"
        const val FORMAT_MP3 = "mp3"
    }
}

/** 持久化 TTS 中转器配置（系统引擎开关、本地 HTTP 中转端口、令牌及默认语音配置）。 */
class KiyoriTtsRelayPreferences(context: Context) {
    private val dataStore = context.applicationContext.kiyoriTtsRelayDataStore

    val configFlow: Flow<KiyoriTtsRelayConfig> = dataStore.data.map { prefs ->
        KiyoriTtsRelayConfig(
            systemTtsEnabled = prefs[KEY_SYSTEM_TTS_ENABLED] ?: true,
            httpServerEnabled = prefs[KEY_HTTP_ENABLED] ?: false,
            httpPort = (prefs[KEY_HTTP_PORT] ?: KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT)
                .coerceIn(KiyoriTtsRelayConfig.MIN_HTTP_PORT, KiyoriTtsRelayConfig.MAX_HTTP_PORT),
            httpAccessToken = prefs[KEY_HTTP_TOKEN].orEmpty(),
            relayProfileId = prefs[KEY_RELAY_PROFILE_ID].orEmpty(),
            defaultFormat = prefs[KEY_DEFAULT_FORMAT]
                ?.takeIf { it == KiyoriTtsRelayConfig.FORMAT_WAV || it == KiyoriTtsRelayConfig.FORMAT_MP3 }
                ?: KiyoriTtsRelayConfig.FORMAT_WAV,
        )
    }

    suspend fun getConfig(): KiyoriTtsRelayConfig = configFlow.first()

    suspend fun update(transform: (KiyoriTtsRelayConfig) -> KiyoriTtsRelayConfig) {
        dataStore.edit { prefs ->
            val current = KiyoriTtsRelayConfig(
                systemTtsEnabled = prefs[KEY_SYSTEM_TTS_ENABLED] ?: true,
                httpServerEnabled = prefs[KEY_HTTP_ENABLED] ?: false,
                httpPort = (prefs[KEY_HTTP_PORT] ?: KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT)
                    .coerceIn(KiyoriTtsRelayConfig.MIN_HTTP_PORT, KiyoriTtsRelayConfig.MAX_HTTP_PORT),
                httpAccessToken = prefs[KEY_HTTP_TOKEN].orEmpty(),
                relayProfileId = prefs[KEY_RELAY_PROFILE_ID].orEmpty(),
                defaultFormat = prefs[KEY_DEFAULT_FORMAT] ?: KiyoriTtsRelayConfig.FORMAT_WAV,
            )
            val next = transform(current)
            prefs[KEY_SYSTEM_TTS_ENABLED] = next.systemTtsEnabled
            prefs[KEY_HTTP_ENABLED] = next.httpServerEnabled
            prefs[KEY_HTTP_PORT] = next.httpPort.coerceIn(
                KiyoriTtsRelayConfig.MIN_HTTP_PORT,
                KiyoriTtsRelayConfig.MAX_HTTP_PORT,
            )
            prefs[KEY_HTTP_TOKEN] = next.httpAccessToken.trim()
            prefs[KEY_RELAY_PROFILE_ID] = next.relayProfileId.trim()
            prefs[KEY_DEFAULT_FORMAT] = if (next.defaultFormat == KiyoriTtsRelayConfig.FORMAT_MP3) {
                KiyoriTtsRelayConfig.FORMAT_MP3
            } else {
                KiyoriTtsRelayConfig.FORMAT_WAV
            }
        }
    }

    private companion object {
        val KEY_SYSTEM_TTS_ENABLED = booleanPreferencesKey("system_tts_enabled")
        val KEY_HTTP_ENABLED = booleanPreferencesKey("http_server_enabled")
        val KEY_HTTP_PORT = intPreferencesKey("http_port")
        val KEY_HTTP_TOKEN = stringPreferencesKey("http_access_token")
        val KEY_RELAY_PROFILE_ID = stringPreferencesKey("relay_profile_id")
        val KEY_DEFAULT_FORMAT = stringPreferencesKey("default_format")
    }
}
