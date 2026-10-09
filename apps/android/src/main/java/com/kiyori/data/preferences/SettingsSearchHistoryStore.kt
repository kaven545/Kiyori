package com.kiyori.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsSearchHistoryDataStore by preferencesDataStore(name = "settings_search_history")

/** 设置查询有独立语义；不把本地设置词写入浏览器历史或交给网页搜索。 */
internal class SettingsSearchHistoryStore internal constructor(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.settingsSearchHistoryDataStore)

    private val key = stringPreferencesKey("queries_v1")
    val history = store.data.map { decode(it[key]) }

    suspend fun record(query: String) {
        if (query.isBlank()) return
        store.edit { it[key] = Json.encodeToString(recordSettingsSearch(decode(it[key]), query)) }
    }

    suspend fun delete(queries: Set<String>) {
        store.edit { it[key] = Json.encodeToString(decode(it[key]).filterNot(queries::contains)) }
    }

    suspend fun clear() { store.edit { it.remove(key) } }

    // 损坏的数据必须报错，不能当成空历史覆盖；页面负责呈现读取/保存失败。
    private fun decode(raw: String?): List<String> = raw?.let { Json.decodeFromString<List<String>>(it) }.orEmpty()
}

internal fun recordSettingsSearch(history: List<String>, query: String): List<String> {
    val normalized = query.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty()) return history
    return (listOf(normalized) + history.filterNot { it.equals(normalized, ignoreCase = true) }).take(50)
}
