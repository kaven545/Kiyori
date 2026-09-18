package com.ai.assistance.operit.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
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
    val categoryOrders: Map<String, List<String>> = emptyMap(),
)

/** 常用、分类顺序与折叠共用一个持久来源；新增键缺省为空，兼容原有设置。 */
internal class ToolboxPreferences(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.toolboxDataStore)
    private val favoritesKey = stringPreferencesKey("favorites")
    private val collapsedKey = stringSetPreferencesKey("collapsed")
    private val categoryOrdersKey = stringPreferencesKey("category_orders")
    val data = store.data.map { values ->
        ToolboxDisplayPreferences(
            favorites = values[favoritesKey]?.let { Json.decodeFromString<List<String>>(it).distinct() } ?: defaultToolboxFavorites,
            collapsed = values[collapsedKey].orEmpty(),
            categoryOrders = values[categoryOrdersKey]?.let {
                Json.decodeFromString<Map<String, List<String>>>(it).mapValues { (_, ids) -> ids.distinct() }
            }.orEmpty(),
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

    suspend fun updateCategoryOrder(id: String, transform: (List<String>) -> List<String>) {
        store.edit { values ->
            val orders = values[categoryOrdersKey]?.let {
                Json.decodeFromString<Map<String, List<String>>>(it)
            }.orEmpty()
            values[categoryOrdersKey] = Json.encodeToString(orders + (id to transform(orders[id].orEmpty()).distinct()))
        }
    }
}
