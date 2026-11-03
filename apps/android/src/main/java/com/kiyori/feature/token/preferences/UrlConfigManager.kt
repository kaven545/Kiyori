package com.kiyori.feature.token.preferences

import com.kiyori.data.serviceconsole.serviceConsolePresets

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.token.model.TabConfig
import com.ai.assistance.operit.ui.features.token.model.UrlConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.urlConfigDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "url_config")

class UrlConfigManager internal constructor(
    private val store: DataStore<Preferences>,
    private val defaultConfig: () -> UrlConfig,
) {
    constructor(context: Context) : this(context.applicationContext.urlConfigDataStore,
        { UrlConfig().localizePresetTabNames(context.applicationContext) })
    companion object {
        private val URL_CONFIG_KEY = stringPreferencesKey("url_config")
        private val SELECTED_PRESET_KEY = stringPreferencesKey("console_preset")
        
    }

    // 完整保存配置，避免序列化器为比较默认值而读取当前语言的 Application 资源。
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val presets: List<UrlConfig> get() = serviceConsolePresets

    private fun savedCustom(preferences: Preferences): UrlConfig {
        val saved = preferences[URL_CONFIG_KEY] ?: return defaultConfig()
        val decoded = try { json.decodeFromString<UrlConfig>(saved) }
        catch (error: Exception) { throw IllegalStateException("Unable to decode saved service website configuration", error) }
        validate(decoded)
        return decoded
    }

    val customConfigFlow: Flow<UrlConfig> = store.data.map(::savedCustom)
    val urlConfigFlow: Flow<UrlConfig> = store.data.map { values ->
        val custom = savedCustom(values)
        val name = values[SELECTED_PRESET_KEY]
        if (name == null) custom else requireNotNull(presets.firstOrNull { it.name == name }) {
            "Saved service console preset is unavailable"
        }
    }

    private fun validate(config: UrlConfig) {
        require(config.name.isNotBlank() && com.kiyori.platform.network.isServiceWebsiteUrl(config.signInUrl)) { "Invalid service website configuration" }
        require(config.tabs.size in 1..4 && config.tabs.all { it.title.isNotBlank() && com.kiyori.platform.network.isServiceWebsiteUrl(it.url) }) { "Invalid service website tabs" }
    }

    /** 预设切换与自定义配置分开保存，切换后仍能找回用户原网站。 */
    suspend fun selectPreset(config: UrlConfig?) {
        require(config == null || config in presets)
        store.edit { values ->
            if (config == null) values.remove(SELECTED_PRESET_KEY) else values[SELECTED_PRESET_KEY] = config.name
        }
    }

    // 保存URL配置
    suspend fun saveUrlConfig(urlConfig: UrlConfig) {
        validate(urlConfig)
        store.edit { preferences ->
            preferences[URL_CONFIG_KEY] = json.encodeToString(urlConfig)
            preferences.remove(SELECTED_PRESET_KEY)
        }
    }

    // 重置为默认配置
    suspend fun resetToDefault() {
        saveUrlConfig(defaultConfig())
    }
}

private fun UrlConfig.localizePresetTabNames(context: Context): UrlConfig {
    if (tabs.isEmpty()) return this

    val mappedTabs = tabs.map { tab ->
        val localizedTitle = when (tab.title) {
            "Chat", "聊天" -> context.getString(R.string.url_tab_chat)
            "Projects", "项目" -> context.getString(R.string.url_tab_projects)
            "Artifacts", "工件" -> context.getString(R.string.url_tab_artifacts)
            "Settings", "设置" -> context.getString(R.string.url_tab_settings)
            "Account", "账户" -> context.getString(R.string.url_tab_account)
            "History", "历史" -> context.getString(R.string.url_tab_history)
            "Help", "帮助" -> context.getString(R.string.url_tab_help)
            "Explore", "探索" -> context.getString(R.string.url_tab_explore)
            "Create", "创建" -> context.getString(R.string.url_tab_create)
            else -> tab.title
        }

        if (localizedTitle == tab.title) tab else TabConfig(title = localizedTitle, url = tab.url)
    }

    return copy(tabs = mappedTabs)
}
