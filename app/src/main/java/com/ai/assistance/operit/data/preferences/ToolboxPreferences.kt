package com.ai.assistance.operit.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.toolboxDataStore by preferencesDataStore(name = "kiyori_toolbox")

internal val defaultToolboxFavorites = listOf("kiyori.document_workbench", "toolbox.text_to_speech", "toolbox.speech_to_text", "toolbox.terminal")

internal data class ToolboxDisplayPreferences(
    val favorites: List<String> = defaultToolboxFavorites,
    val collapsed: Set<String> = emptySet(),
)

/** 常用与折叠只有一个持久来源；页面和设置都从同一 DataStore 观察，不缓存第二份偏好。 */
internal class ToolboxPreferences(context: Context) {
    private val store = context.applicationContext.toolboxDataStore
    private val favoritesKey = stringPreferencesKey("favorites")
    private val collapsedKey = stringSetPreferencesKey("collapsed")
    val data = store.data.map { values ->
        ToolboxDisplayPreferences(
            favorites = values[favoritesKey]?.let { Json.decodeFromString<List<String>>(it).distinct() } ?: defaultToolboxFavorites,
            collapsed = values[collapsedKey].orEmpty(),
        )
    }

    suspend fun updateFavorites(transform: (List<String>) -> List<String>) {
        store.edit { values ->
            val current = values[favoritesKey]?.let { Json.decodeFromString<List<String>>(it) } ?: defaultToolboxFavorites
            values[favoritesKey] = Json.encodeToString(transform(current).distinct())
        }
    }

    suspend fun toggleCategory(id: String) {
        store.edit { values ->
            val current = values[collapsedKey].orEmpty()
            values[collapsedKey] = if (id in current) current - id else current + id
        }
    }
}
