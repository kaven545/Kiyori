package com.kiyori.feature.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kiyori.data.preferences.MAX_RECENT_TOOL_IDS
import com.kiyori.data.preferences.ToolboxPreferences
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.data.preferences.appendRecentToolId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolboxRefactorTest {

    @Test
    fun `appendRecentToolId deduplicates moves to front and caps at limit`() {
        var list = emptyList<String>()
        repeat(10) { idx ->
            list = appendRecentToolId(list, "tool.$idx")
        }
        assertEquals(MAX_RECENT_TOOL_IDS, list.size)
        assertEquals("tool.9", list.first())
        assertEquals("tool.2", list.last())

        val promoted = appendRecentToolId(list, "tool.5")
        assertEquals(MAX_RECENT_TOOL_IDS, promoted.size)
        assertEquals("tool.5", promoted.first())
        assertEquals(1, promoted.count { it == "tool.5" })

        val unchanged = appendRecentToolId(promoted, "   ")
        assertEquals(promoted, unchanged)
    }

    @Test
    fun `recent tools persist cleanly and tolerate corrupted recent_tool_ids json`() = runBlocking {
        val store = InMemoryPreferencesStore()
        val prefs = ToolboxPreferences(store)

        prefs.recordToolUsed("kiyori.music")
        prefs.recordToolUsed("kiyori.document_workbench")
        prefs.recordToolUsed("kiyori.music")

        assertEquals(
            listOf("kiyori.music", "kiyori.document_workbench"),
            prefs.data.first().recentToolIds,
        )

        prefs.clearRecentTools()
        assertTrue(prefs.data.first().recentToolIds.isEmpty())

        // 损坏的 recent_tool_ids_v1 不得导致整个工具箱偏好读取失败
        store.edit { it[stringPreferencesKey("recent_tool_ids_v1")] = "{not-json" }
        val recovered = prefs.data.first()
        assertTrue(recovered.recentToolIds.isEmpty())
        assertEquals(ToolboxViewMode.LIST, recovered.viewMode)
    }

    @Test
    fun `unknown view_mode enum safely falls back to LIST without crashing toolbox`() = runBlocking {
        val store = InMemoryPreferencesStore()
        val prefs = ToolboxPreferences(store)
        store.edit { it[stringPreferencesKey("view_mode_v1")] = "FUTURE_MODE_V9" }

        val state = prefs.data.first()
        assertEquals(ToolboxViewMode.LIST, state.viewMode)
    }

    @Test
    fun `recentToolboxItems projects only visible existing tools in MRU order`() {
        val tools = listOf(
            ToolboxItem("a", "A", "", Icons.Outlined.Build, ToolboxCategory.CONTENT),
            ToolboxItem("b", "B", "", Icons.Outlined.Build, ToolboxCategory.TEXT),
            ToolboxItem("c", "C", "", Icons.Outlined.Build, ToolboxCategory.AI),
        )
        val projected = recentToolboxItems(tools, listOf("c", "removed", "a", "c"))
        assertEquals(listOf("c", "a"), projected.map { it.id })
    }

    private class InMemoryPreferencesStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data = state.asStateFlow()
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                transform(state.value.toMutablePreferences()).also { state.value = it.toPreferences() }
            }
    }
}
