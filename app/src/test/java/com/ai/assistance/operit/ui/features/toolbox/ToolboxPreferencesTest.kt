package com.ai.assistance.operit.ui.features.toolbox

import android.util.Log
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.ai.assistance.operit.data.preferences.ToolboxPreferences
import com.ai.assistance.operit.data.preferences.defaultToolboxFavorites
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import org.mockito.Mockito

class ToolboxPreferencesTest {
    @get:Rule val folder = TemporaryFolder()
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO)
    private val store = TestStore()
    private val preferences = ToolboxPreferences(store)

    @After fun close() = runBlocking { scope.cancel(); job.join() }

    @Test fun `old favorites and collapse data remain readable without category order key`() = runBlocking {
        val disk = PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("toolbox.preferences_pb") }
        disk.edit {
            it[stringPreferencesKey("favorites")] = "[\"custom\",\"hidden\",\"custom\"]"
            it[stringSetPreferencesKey("collapsed")] = setOf("favorites", "CONTENT")
        }
        val state = ToolboxPreferences(disk).data.first()
        assertEquals(listOf("custom", "hidden"), state.favorites)
        assertEquals(setOf("favorites", "CONTENT"), state.collapsed)
        assertTrue(state.categoryOrders.isEmpty())
    }

    @Test fun `category updates preserve other groups favorites and collapse across owners`() = runBlocking {
        preferences.toggleCategory("CONTENT")
        preferences.updateCategoryOrder("CONTENT") { listOf("b", "a", "b") }
        preferences.updateCategoryOrder("EXTENSION") { listOf("hidden", "c") }
        preferences.updateFavorites { listOf("a", "b") }
        preferences.updateCategoryOrder("CONTENT") { moveToolboxItem(it, "a", "b") }
        val state = ToolboxPreferences(store).data.first()
        assertEquals(listOf("a", "b"), state.categoryOrders["CONTENT"])
        assertEquals(listOf("hidden", "c"), state.categoryOrders["EXTENSION"])
        assertEquals(listOf("a", "b"), state.favorites)
        assertEquals(setOf("CONTENT"), state.collapsed)
    }

    @Test fun `explicitly empty favorites do not reset to defaults`() = runBlocking {
        assertEquals(defaultToolboxFavorites, preferences.data.first().favorites)
        preferences.updateFavorites { emptyList() }
        preferences.updateCategoryOrder("CONTENT") { listOf("a") }
        assertTrue(ToolboxPreferences(store).data.first().favorites.isEmpty())
    }

    @Test fun `successful save exposes committed order before interactions unlock`() = runBlocking {
        val state = ToolboxPreferenceState(preferences)
        state.value = preferences.data.first()
        assertTrue(state.save { updateCategoryOrder("CONTENT") { listOf("b", "a") } })
        assertEquals(listOf("b", "a"), state.value?.categoryOrders?.get("CONTENT"))
        assertFalse(state.saving)
        assertNull(state.error)
    }

    @Test fun `failed write keeps prior value exposes error and unlocks retry`() = runBlocking {
        val failingStore = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                throw IOException("Test write failure")
            }
        }
        val state = ToolboxPreferenceState(ToolboxPreferences(failingStore))
        state.value = state.store.data.first()
        val original = state.value
        Mockito.mockStatic(Log::class.java).use {
            assertFalse(state.save { updateFavorites { emptyList() } })
        }
        assertEquals(original, state.value)
        assertNotNull(state.error)
        assertFalse(state.saving)
    }

    // DataStore 1.0 的 File.renameTo 无法在 Windows 覆盖既有文件；连续事务使用仓库已有的
    // 内存 DataStore 测试模式，仍执行生产 edit、JSON 编解码及互斥读改写。文件兼容单独验证。
    private class TestStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data = state.asStateFlow()
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                transform(state.value.toMutablePreferences()).also { state.value = it.toPreferences() }
            }
    }
}
