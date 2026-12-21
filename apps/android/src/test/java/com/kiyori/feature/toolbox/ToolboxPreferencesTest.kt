package com.kiyori.feature.toolbox

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.kiyori.data.preferences.ToolboxPreferences
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.data.preferences.defaultToolboxFavorites
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito

class ToolboxPreferencesTest {
    @get:Rule val folder = TemporaryFolder()
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO)
    private val store = TestStore()
    private val preferences = ToolboxPreferences(store)

    @After fun close() = runBlocking { scope.cancel(); job.join() }

    @Test fun `layout defaults to list and stable names survive a new preference owner`() = runBlocking {
        assertEquals(ToolboxViewMode.LIST, preferences.data.first().viewMode)
        preferences.updateFavorites { listOf("test.tool") }
        preferences.setToolColor("test.tool", "BROWSER")
        preferences.toggleCategory("CONTENT")
        preferences.updateCategoryOrder("CONTENT") { listOf("test.tool") }
        val before = preferences.data.first()
        preferences.setViewMode(ToolboxViewMode.CAPSULES)
        assertEquals("CAPSULES", store.data.first()[stringPreferencesKey("view_mode_v1")])
        assertEquals(before.copy(viewMode = ToolboxViewMode.CAPSULES), ToolboxPreferences(store).data.first())
        preferences.setViewMode(ToolboxViewMode.LIST)
        assertEquals(before, ToolboxPreferences(store).data.first())
    }

    @Test fun `grid preserves the legacy view name and resets independently`() = runBlocking {
        preferences.setViewMode(ToolboxViewMode.CAPSULES)
        preferences.setViewMode(ToolboxViewMode.GRID)
        assertEquals("CAPSULES", store.data.first()[stringPreferencesKey("view_mode_v1")])
        assertEquals(ToolboxViewMode.GRID, ToolboxPreferences(store).data.first().viewMode)
        preferences.setViewMode(ToolboxViewMode.LIST)
        assertEquals(ToolboxViewMode.LIST, preferences.data.first().viewMode)
        preferences.setViewMode(ToolboxViewMode.GRID)
        preferences.resetLayout()
        assertEquals(ToolboxViewMode.LIST, preferences.data.first().viewMode)
    }

    @Test fun `workbench visibility is reversible and never rewrites favorites or shortcuts`() = runBlocking {
        preferences.updateFavorites { listOf("offline", "a") }
        preferences.updateAiDrawerShortcuts { listOf("a", "b") }
        preferences.setToolColor("a", "BROWSER")
        val before = preferences.data.first()
        preferences.setToolsVisible(setOf("a", "offline"), false)
        preferences.setToolsVisible(setOf("a"), true)
        assertEquals(before.copy(hiddenToolIds = setOf("offline")), ToolboxPreferences(store).data.first())
        preferences.setToolsVisible(setOf("offline"), true)
        assertEquals(before, preferences.data.first())
    }

    @Test fun `layout selection persists its stable name on disk without modifying default shortcuts`() = runBlocking {
        val disk = PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("layout.preferences_pb") }
        val owner = ToolboxPreferences(disk)
        owner.setViewMode(ToolboxViewMode.CAPSULES)
        val state = ToolboxPreferences(disk).data.first()
        assertEquals(ToolboxViewMode.CAPSULES, state.viewMode)
        assertEquals(listOf("toolbox.memory_library"), state.aiDrawerShortcuts)
        assertEquals(defaultToolboxFavorites, state.favorites)
    }

    @Test fun `default drawer shortcut keeps memory only and explicit removal survives reload`() = runBlocking {
        assertEquals(listOf("toolbox.memory_library"), preferences.data.first().aiDrawerShortcuts)
        preferences.updateAiDrawerShortcuts { emptyList() }
        assertTrue(ToolboxPreferences(store).data.first().aiDrawerShortcuts.isEmpty())
        assertEquals(defaultToolboxFavorites, preferences.data.first().favorites)
    }

    @Test fun `explicit stored drawer shortcuts are preserved without forcing projects entry`() = runBlocking {
        val key = stringPreferencesKey("ai_drawer_shortcuts_v1")
        store.edit { it[key] = "[]" }
        assertEquals(emptyList<String>(), preferences.data.first().aiDrawerShortcuts)
        store.edit { it[key] = """["custom","disabled","custom"]""" }
        assertEquals(listOf("custom", "disabled"), preferences.data.first().aiDrawerShortcuts)
        preferences.updateAiDrawerShortcuts { it.reversed() }
        assertEquals(listOf("disabled", "custom"), ToolboxPreferences(store).data.first().aiDrawerShortcuts)
        preferences.updateAiDrawerShortcuts { it + "main.projects" }
        assertEquals(listOf("disabled", "custom", "main.projects"), ToolboxPreferences(store).data.first().aiDrawerShortcuts)
        preferences.updateAiDrawerShortcuts { it - "main.projects" }
        assertEquals(listOf("disabled", "custom"), ToolboxPreferences(store).data.first().aiDrawerShortcuts)
    }

    @Test fun `concurrent shortcut additions are idempotent and preserve unrelated display preferences`() = runBlocking {
        preferences.setToolColor("toolbox.memory_library", "BROWSER")
        preferences.updateFavorites { listOf("custom") }
        (1..20).map { index -> async(Dispatchers.Default) {
            preferences.updateAiDrawerShortcuts { it + "tool-$index" + "tool-$index" }
        } }.awaitAll()
        val state = preferences.data.first()
        assertEquals(21, state.aiDrawerShortcuts.size)
        assertEquals((1..20).map { "tool-$it" }.toSet() + setOf("toolbox.memory_library"), state.aiDrawerShortcuts.toSet())
        assertEquals("BROWSER", state.colors["toolbox.memory_library"])
        assertEquals(listOf("custom"), state.favorites)
    }

    @Test fun `shortcut ordering preserves disabled extensions and never changes toolbox order`() = runBlocking {
        preferences.updateAiDrawerShortcuts { listOf("a", "disabled", "b") }
        preferences.updateCategoryOrder("AI") { listOf("b", "a") }
        preferences.updateAiDrawerShortcuts { stored ->
            mergeToolboxVisibleOrder(stored, moveToolboxItem(stored.filter { it != "disabled" }, "b", ToolboxMove.FIRST))
        }
        assertEquals(listOf("b", "disabled", "a"), preferences.data.first().aiDrawerShortcuts)
        assertEquals(listOf("b", "a"), preferences.data.first().categoryOrders["AI"])
        preferences.updateAiDrawerShortcuts { it - "a" }
        assertEquals(listOf("b", "disabled"), preferences.data.first().aiDrawerShortcuts)
    }

    @Test fun `invalid shortcut writes do not change persisted state and legacy aliases migrate once`() = runBlocking {
        store.edit { it[stringPreferencesKey("ai_drawer_shortcuts_v1")] =
            "[\"toolbox.bilibili_library\",\"disabled\",\"toolbox.bilibili_bangumi\"]" }
        assertEquals(listOf("toolbox.bilibili", "disabled"), preferences.data.first().aiDrawerShortcuts)
        assertFalse(store.data.first()[stringPreferencesKey("ai_drawer_shortcuts_v1")]!!.contains("bilibili_library"))
        val before = preferences.data.first()
        try { preferences.updateAiDrawerShortcuts { it + " " }; fail("blank ID accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals(before, preferences.data.first())
    }

    @Test fun `bilibili migration commits merged references before first emission`() = runBlocking {
        store.edit {
            it[stringPreferencesKey("favorites")] = "[\"toolbox.bilibili_bangumi\",\"other\",\"toolbox.bilibili_library\"]"
            it[stringPreferencesKey("tool_colors")] = "{\"toolbox.bilibili_library\":\"BROWSER\"}"
        }
        val value = preferences.data.first()
        assertEquals(listOf("toolbox.bilibili", "other"), value.favorites)
        assertEquals("BROWSER", value.colors["toolbox.bilibili"])
        assertFalse(store.data.first()[stringPreferencesKey("favorites")]!!.contains("bilibili_bangumi"))
        assertEquals(value, preferences.data.first())
    }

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
        assertEquals(listOf("kiyori.document_workbench", "kiyori.music"), preferences.data.first().favorites)
        assertEquals(defaultToolboxFavorites, preferences.data.first().favorites)
        preferences.updateFavorites { emptyList() }
        preferences.updateCategoryOrder("CONTENT") { listOf("a") }
        assertTrue(ToolboxPreferences(store).data.first().favorites.isEmpty())
    }

    @Test fun `colors survive owner recreation and independent membership or ordering changes`() = runBlocking {
        assertTrue(preferences.data.first().colors.isEmpty())
        preferences.setToolColor("tool:one", "BROWSER")
        preferences.setToolColor("tool:two", "BROWSER")
        preferences.updateFavorites { listOf("tool:new") }
        preferences.updateCategoryOrder("CONTENT") { listOf("tool:new", "tool:one") }
        preferences.toggleCategory("CONTENT")
        val restored = ToolboxPreferences(store).data.first()
        assertEquals(mapOf("tool:one" to "BROWSER", "tool:two" to "BROWSER"), restored.colors)
        assertEquals(listOf("tool:new"), restored.favorites)
    }

    @Test fun `resetting one color or all colors preserves unrelated display preferences`() = runBlocking {
        preferences.setToolColor("a", "BROWSER")
        preferences.setToolColor("disabled", "AI_ASSISTANT")
        preferences.setToolColor("a", null)
        assertEquals(mapOf("disabled" to "AI_ASSISTANT"), preferences.data.first().colors)
        preferences.updateFavorites { listOf("disabled", "a") }
        preferences.clearToolColors()
        assertTrue(preferences.data.first().colors.isEmpty())
        assertEquals(listOf("disabled", "a"), preferences.data.first().favorites)
    }

    @Test fun `custom groups preserve stable identity through rename reorder and owner recreation`() = runBlocking {
        preferences.createGroup("  我的工具  ")
        val id = preferences.data.first().layout.groups.single().id
        preferences.renameGroup(id, "日常使用")
        preferences.updateGroupOrder { listOf(id) + (it - id) }
        val state = ToolboxPreferences(store).data.first()
        assertEquals("日常使用", state.layout.groups.single().title)
        assertEquals(id, state.layout.orderedGroups().first().id)
        assertTrue(id.startsWith("custom:"))
        assertEquals("未分组", state.layout.orderedGroups().first { it.id == "EXTENSION" }.title)
    }

    @Test fun `moving tools atomically updates ownership and appends after existing and hidden target tools`() = runBlocking {
        preferences.createGroup("收藏分类")
        val id = preferences.data.first().layout.groups.single().id
        preferences.updateCategoryOrder("CONTENT") { listOf("a", "old-hidden", "b") }
        preferences.updateCategoryOrder(id) { listOf("target-hidden") }
        preferences.updateFavorites { listOf("b", "a") }
        preferences.setToolColor("a", "BROWSER")
        preferences.moveToolsToGroup(linkedSetOf("a", "b"), id, listOf("target-new"))
        val state = preferences.data.first()
        assertEquals(mapOf("a" to id, "b" to id), state.layout.assignments)
        assertEquals(listOf("old-hidden"), state.categoryOrders["CONTENT"])
        assertEquals(listOf("target-hidden", "target-new", "a", "b"), state.categoryOrders[id])
        assertEquals(listOf("b", "a"), state.favorites)
        assertEquals("BROWSER", state.colors["a"])
    }

    @Test fun `group deletion and movement reject changes made after impact preview`() = runBlocking {
        preferences.createGroup("Group")
        val preview = preferences.data.first().layout
        val id = preview.groups.single().id
        preferences.moveToolsToGroup(setOf("new"), id, emptyList())
        val current = preferences.data.first()
        try {
            preferences.deleteGroup(id, preview)
            fail("An additional member was moved unexpectedly")
        } catch (_: IllegalArgumentException) { }
        try {
            preferences.moveToolsToGroup(setOf("new"), "TEXT", emptyList(), preview)
            fail("Accepted stale membership")
        } catch (_: IllegalArgumentException) { }
        assertEquals(current, preferences.data.first())
    }

    @Test fun `stale drag cannot rewrite a deleted group`() = runBlocking {
        preferences.createGroup("Temp")
        val before = preferences.data.first()
        val id = before.layout.groups.single().id
        preferences.deleteGroup(id)
        val removed = preferences.data.first()
        try {
            preferences.updateCategoryOrder(id, before.layout) { listOf("a") }
            fail("Accepted obsolete drag")
        } catch (_: IllegalArgumentException) { }
        assertEquals(removed, preferences.data.first())
    }

    @Test fun `deleting populated group moves hidden members into ungrouped and removes only its display metadata`() = runBlocking {
        preferences.createGroup("待整理")
        val id = preferences.data.first().layout.groups.single().id
        preferences.moveToolsToGroup(linkedSetOf("hidden", "a"), id, emptyList())
        preferences.toggleCategory(id)
        preferences.updateCategoryOrder("EXTENSION") { listOf("existing") }
        preferences.deleteGroup(id)
        val state = preferences.data.first()
        assertTrue(state.layout.groups.isEmpty())
        assertEquals(mapOf("hidden" to "EXTENSION", "a" to "EXTENSION"), state.layout.assignments)
        assertEquals(listOf("existing", "hidden", "a"), state.categoryOrders["EXTENSION"])
        assertFalse(id in state.categoryOrders)
        assertFalse(id in state.collapsed)
    }

    @Test fun `invalid and duplicate group operations leave persisted layout intact`() = runBlocking {
        preferences.createGroup("PDF")
        val original = preferences.data.first()
        suspend fun rejected(action: suspend () -> Unit) {
            try { action(); fail("Expected validation failure") } catch (_: IllegalArgumentException) { }
            assertEquals(original, preferences.data.first())
        }
        rejected { preferences.createGroup("ｐｄｆ") }
        rejected { preferences.createGroup("影音阅读") }
        rejected { preferences.createGroup(" ") }
        rejected { preferences.deleteGroup("CONTENT") }
        rejected { preferences.moveToolsToGroup(setOf("a"), "missing", emptyList()) }
        rejected { preferences.updateGroupOrder { it + it.first() } }
    }

    @Test fun `new built in group names never invalidate saved custom groups or favorites`() = runBlocking {
        store.edit {
            it[stringPreferencesKey("layout_v1")] = """{"groups":[{"id":"custom:reading","title":"影音阅读"},{"id":"custom:text","title":"文本处理"}],"assignments":{"toolbox.text_to_speech":"custom:text"}}"""
            it[stringPreferencesKey("favorites")] = """["toolbox.terminal","toolbox.text_to_speech"]"""
        }
        val restored = preferences.data.first()
        assertEquals(listOf("toolbox.terminal", "toolbox.text_to_speech"), restored.favorites)
        assertEquals("custom:text", restored.layout.assignments["toolbox.text_to_speech"])
        assertEquals(2, restored.layout.groups.size)
        preferences.renameGroup("custom:text", "我的文本")
        assertEquals("我的文本", preferences.data.first().layout.groups.last().title)
    }

    @Test fun `concurrent duplicate group creation commits only one stable identity`() = runBlocking {
        val results = listOf(" Daily ", "Ｄａｉｌｙ").map { title ->
            async(Dispatchers.Default) { runCatching { preferences.createGroup(title) }.isSuccess }
        }.awaitAll()
        assertEquals(1, results.count { it })
        assertEquals(1, preferences.data.first().layout.groups.size)
    }

    @Test fun `malformed layout cannot be overwritten by a group operation`() = runBlocking {
        val key = stringPreferencesKey("layout_v1")
        val raw = "{broken"
        store.edit { it[key] = raw }
        try { preferences.createGroup("new"); fail("Expected malformed schema") } catch (_: IllegalArgumentException) { }
        assertEquals(raw, store.data.first()[key])
    }

    @Test fun `unsupported layout is reported without overwriting the original bytes`() = runBlocking {
        val key = stringPreferencesKey("layout_v1")
        val raw = "{\"version\":2}"
        store.edit { it[key] = raw }
        try { preferences.data.first(); fail("Expected unsupported schema") } catch (_: IllegalArgumentException) { }
        try { preferences.createGroup("new"); fail("Expected unsupported schema") } catch (_: IllegalArgumentException) { }
        assertEquals(raw, store.data.first()[key])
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
