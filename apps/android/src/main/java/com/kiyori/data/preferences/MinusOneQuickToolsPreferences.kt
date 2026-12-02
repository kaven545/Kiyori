package com.kiyori.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.minusOneQuickToolsDataStore by preferencesDataStore(name = "kiyori_minus_one_quick_tools")

internal const val MINUS_ONE_TOOL_UPDATE = "builtin.update"
internal const val MINUS_ONE_TOOL_MANUAL = "builtin.manual"
internal const val MINUS_ONE_TOOL_VERSION = "builtin.version"
internal const val MINUS_ONE_TOOL_SEARCH = "builtin.search"
internal const val MINUS_ONE_TOOL_TOOLBOX = "builtin.toolbox"
internal const val MINUS_ONE_TOOL_CLEANUP = "builtin.cleanup"
internal const val MINUS_ONE_TOOL_BACKUP = "builtin.backup"
internal const val MINUS_ONE_TOOL_EXIT = "builtin.exit"
internal const val MINUS_ONE_TOOLBOX_PREFIX = "toolbox:"
internal fun minusOneToolboxShortcutId(toolboxItemId: String): String = "$MINUS_ONE_TOOLBOX_PREFIX$toolboxItemId"

internal val defaultMinusOneQuickToolIds: List<String> = listOf(
    MINUS_ONE_TOOL_UPDATE, MINUS_ONE_TOOL_MANUAL, MINUS_ONE_TOOL_VERSION, MINUS_ONE_TOOL_SEARCH,
    MINUS_ONE_TOOL_TOOLBOX, MINUS_ONE_TOOL_CLEANUP, MINUS_ONE_TOOL_BACKUP, MINUS_ONE_TOOL_EXIT,
)

internal data class MinusOneQuickToolsState(
    val pinnedIds: List<String> = defaultMinusOneQuickToolIds,
    val colors: Map<String, String> = emptyMap(),
)

internal enum class MinusOneQuickToolMove { FIRST, LAST, PREVIOUS, NEXT }

private fun List<String>.normalized(): List<String> = filter(String::isNotBlank).distinct()

internal fun <T> projectMinusOnePinnedTools(catalogById: Map<String, T>, pinnedIds: List<String>): List<T> =
    pinnedIds.normalized().mapNotNull(catalogById::get)

/** 只替换可见槽位，停用扩展仍保留原槽；新增项放到末尾。 */
internal fun mergeMinusOneVisibleOrder(storedPinnedIds: List<String>, reorderedVisibleIds: List<String>): List<String> {
    val visible = reorderedVisibleIds.normalized()
    val pending = ArrayDeque(visible)
    val visibleSet = visible.toSet()
    return storedPinnedIds.normalized().map { if (it in visibleSet) pending.removeFirst() else it } + pending
}

internal fun moveMinusOneQuickTool(visibleIds: List<String>, id: String, move: MinusOneQuickToolMove): List<String> {
    val from = visibleIds.indexOf(id)
    if (from < 0) return visibleIds
    val to = when (move) {
        MinusOneQuickToolMove.FIRST -> 0
        MinusOneQuickToolMove.LAST -> visibleIds.lastIndex
        MinusOneQuickToolMove.PREVIOUS -> (from - 1).coerceAtLeast(0)
        MinusOneQuickToolMove.NEXT -> (from + 1).coerceAtMost(visibleIds.lastIndex)
    }
    return if (from == to) visibleIds else visibleIds.toMutableList().apply { add(to, removeAt(from)) }
}

internal fun moveMinusOneQuickToolTo(visibleIds: List<String>, fromId: String, toId: String): List<String> {
    val from = visibleIds.indexOf(fromId)
    val to = visibleIds.indexOf(toId)
    return if (from < 0 || to < 0 || from == to) visibleIds
    else visibleIds.toMutableList().apply { add(to, removeAt(from)) }
}

/** 两个展示面只委托此 owner；读写/解码错误向调用方传播，绝不覆盖为默认或空配置。 */
internal class MinusOneQuickToolsPreferences(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.minusOneQuickToolsDataStore)

    private val pinnedKey = stringPreferencesKey("pinned_ids_v1")
    private val colorsKey = stringPreferencesKey("colors_v1")
    private fun readPinned(values: Preferences): List<String> =
        values[pinnedKey]?.let { Json.decodeFromString<List<String>>(it).normalized() } ?: defaultMinusOneQuickToolIds
    private fun readColors(values: Preferences): Map<String, String> =
        values[colorsKey]?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty()
            .filter { (id, color) -> id.isNotBlank() && color.isNotBlank() }

    val data: Flow<MinusOneQuickToolsState> = store.data.map { MinusOneQuickToolsState(readPinned(it), readColors(it)) }

    suspend fun updatePinnedIds(transform: (List<String>) -> List<String>) {
        store.edit { it[pinnedKey] = Json.encodeToString(transform(readPinned(it)).normalized()) }
    }
    suspend fun addShortcut(id: String) {
        require(id.isNotBlank())
        updatePinnedIds { it + id }
    }
    suspend fun removeShortcut(id: String) = updatePinnedIds { it - id }

    suspend fun moveVisible(id: String, visibleIds: List<String>, move: MinusOneQuickToolMove) {
        store.edit { values ->
            val stored = readPinned(values)
            val visible = stored.filter { it in visibleIds.toSet() }
            values[pinnedKey] = Json.encodeToString(mergeMinusOneVisibleOrder(stored, moveMinusOneQuickTool(visible, id, move)))
        }
    }

    suspend fun commitVisibleOrder(reorderedVisibleIds: List<String>, knownVisibleIds: Set<String>) {
        store.edit { values ->
            val stored = readPinned(values)
            // 拖动期间被移除的项不能复活，新加入项也不能因旧草稿丢失。
            val currentVisible = stored.filter { it in knownVisibleIds }
            val requested = reorderedVisibleIds.normalized().filter { it in currentVisible }
            val merged = mergeMinusOneVisibleOrder(stored, requested + currentVisible.filter { it !in requested })
            values[pinnedKey] = Json.encodeToString(merged)
        }
    }

    suspend fun setColor(id: String, colorName: String?) {
        require(id.isNotBlank())
        require(colorName == null || colorName.isNotBlank())
        store.edit { values ->
            val colors = readColors(values)
            values[colorsKey] = Json.encodeToString(if (colorName == null) colors - id else colors + (id to colorName))
        }
    }
    suspend fun resetToDefaults() {
        store.edit { it.remove(pinnedKey); it.remove(colorsKey) }
    }
}
