package com.kiyori.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = android.app.Application::class)
class MinusOneQuickToolsPreferencesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `default ids retain the original eight stable entries in order`() {
        assertEquals(listOf("builtin.update", "builtin.manual", "builtin.version", "builtin.search", "builtin.toolbox",
            "builtin.cleanup", "builtin.backup", "builtin.exit"), defaultMinusOneQuickToolIds)
        assertEquals("toolbox:kiyori.music", minusOneToolboxShortcutId("kiyori.music"))
    }

    @Test fun `all moves use stable ids and respect boundaries`() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), moveMinusOneQuickTool(ids, "b", MinusOneQuickToolMove.FIRST))
        assertEquals(listOf("a", "c", "b"), moveMinusOneQuickTool(ids, "b", MinusOneQuickToolMove.LAST))
        assertEquals(listOf("b", "a", "c"), moveMinusOneQuickTool(ids, "b", MinusOneQuickToolMove.PREVIOUS))
        assertEquals(listOf("a", "c", "b"), moveMinusOneQuickTool(ids, "b", MinusOneQuickToolMove.NEXT))
        for (move in listOf(MinusOneQuickToolMove.FIRST, MinusOneQuickToolMove.PREVIOUS)) assertSame(ids, moveMinusOneQuickTool(ids, "a", move))
        for (move in listOf(MinusOneQuickToolMove.LAST, MinusOneQuickToolMove.NEXT)) assertSame(ids, moveMinusOneQuickTool(ids, "c", move))
        MinusOneQuickToolMove.entries.forEach { assertSame(ids, moveMinusOneQuickTool(ids, "missing", it)) }
        assertEquals(listOf("b", "c", "a"), moveMinusOneQuickToolTo(ids, "a", "c"))
        assertEquals(listOf("c", "a", "b"), moveMinusOneQuickToolTo(ids, "c", "a"))
        assertSame(ids, moveMinusOneQuickToolTo(ids, "a", "a"))
        assertSame(ids, moveMinusOneQuickToolTo(ids, "missing", "a"))
        assertSame(ids, moveMinusOneQuickToolTo(ids, "a", "missing"))
        assertTrue(moveMinusOneQuickTool(emptyList(), "a", MinusOneQuickToolMove.NEXT).isEmpty())
    }

    @Test fun `projection normalizes ids and skips unavailable extensions without erasing slots`() {
        val stored = listOf("a", "offline", "b", "a", " ")
        assertEquals(listOf(1, 2), projectMinusOnePinnedTools(mapOf("a" to 1, "b" to 2), stored))
        assertEquals(listOf("b", "offline", "a", "new"), mergeMinusOneVisibleOrder(stored, listOf("b", "a", "new", "b", "")))
        assertEquals(listOf("a", "offline", "b"), mergeMinusOneVisibleOrder(stored, emptyList()))
        assertEquals(listOf(1, 3, 2), projectMinusOnePinnedTools(mapOf("a" to 1, "b" to 2, "offline" to 3), stored))
    }

    private fun diskTest(block: suspend (MinusOneQuickToolsPreferences, DataStore<Preferences>) -> Unit) = runBlocking {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)
        val file = folder.root.resolve("quick.preferences_pb")
        lateinit var expected: MinusOneQuickToolsState
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            block(MinusOneQuickToolsPreferences(store), store)
            expected = MinusOneQuickToolsPreferences(store).data.first()
        } finally { scope.cancel(); job.join() }
        // 真正销毁 store 后重新打开同一个文件，验证磁盘而不是仅验证内存流。
        val secondJob = SupervisorJob()
        val secondScope = CoroutineScope(secondJob + Dispatchers.IO)
        try {
            val reopened = PreferenceDataStoreFactory.create(scope = secondScope) { file }
            assertEquals(expected, MinusOneQuickToolsPreferences(reopened).data.first())
        } finally { secondScope.cancel(); secondJob.join() }
    }

    @Test fun `first read defaults and explicit empty configuration survives disk reopen`() = runBlocking {
        val file = folder.root.resolve("empty.preferences_pb")
        suspend fun readAndWrite(first: Boolean) {
            val job = SupervisorJob()
            val scope = CoroutineScope(job + Dispatchers.IO)
            try {
                val owner = MinusOneQuickToolsPreferences(PreferenceDataStoreFactory.create(scope = scope) { file })
                if (first) {
                    assertEquals(defaultMinusOneQuickToolIds, owner.data.first().pinnedIds)
                    defaultMinusOneQuickToolIds.forEach { owner.removeShortcut(it) }
                }
                assertEquals(emptyList<String>(), owner.data.first().pinnedIds)
            } finally { scope.cancel(); job.join() }
        }
        readAndWrite(true)
        readAndWrite(false)
    }

    @Test fun `adding builtins and toolbox entries normalizes without losing hidden ids`() = diskTest { owner, store ->
        owner.addShortcut("builtin.browser")
        owner.addShortcut(minusOneToolboxShortcutId("kiyori.music"))
        owner.addShortcut("builtin.browser")
        assertEquals(defaultMinusOneQuickToolIds + listOf("builtin.browser", "toolbox:kiyori.music"), owner.data.first().pinnedIds)
        store.edit { it[stringPreferencesKey("pinned_ids_v1")] = "[\"a\",\" \",\"a\",\"offline\"]" }
        assertEquals(listOf("a", "offline"), owner.data.first().pinnedIds)
        owner.updatePinnedIds { it + listOf("", "b", "b") }
        assertEquals(listOf("a", "offline", "b"), owner.data.first().pinnedIds)
        try { owner.addShortcut(" "); fail("blank id accepted") } catch (_: IllegalArgumentException) { }
    }

    @Test fun `all twelve colors persist by name and null restores the default`() = diskTest { owner, store ->
        val names = listOf("ACCOUNT_CONNECTION", "AI_ASSISTANT", "MINI_APP", "BROWSER", "DOWNLOADS", "FILE_MANAGER",
            "VIDEO_PLAYER", "MUSIC_PLAYER", "AD_BLOCKER", "APPEARANCE", "DATA_BACKUP", "MORE_FEATURES")
        names.forEach { name -> owner.setColor("a", name); assertEquals(name, MinusOneQuickToolsPreferences(store).data.first().colors["a"]) }
        owner.setColor("a", null)
        assertTrue(owner.data.first().colors.isEmpty())
        store.edit { it[stringPreferencesKey("colors_v1")] = "{\"\":\"BROWSER\",\"a\":\" \",\"b\":\"BROWSER\"}" }
        assertEquals(mapOf("b" to "BROWSER"), owner.data.first().colors)
        try { owner.setColor("a", " "); fail("blank color accepted") } catch (_: IllegalArgumentException) { }
    }

    @Test fun `button and drag order persist while preserving concurrent additions removals and unavailable slots`() = diskTest { owner, store ->
        owner.updatePinnedIds { listOf("a", "offline", "b", "c") }
        owner.moveVisible("c", listOf("a", "b", "c"), MinusOneQuickToolMove.FIRST)
        assertEquals(listOf("c", "offline", "a", "b"), MinusOneQuickToolsPreferences(store).data.first().pinnedIds)
        owner.removeShortcut("a")
        owner.addShortcut("concurrent")
        owner.commitVisibleOrder(listOf("b", "a", "c"), setOf("a", "b", "c"))
        assertEquals(listOf("b", "offline", "c", "concurrent"), owner.data.first().pinnedIds)
        owner.commitVisibleOrder(listOf("c"), setOf("b", "c"))
        assertEquals(listOf("c", "offline", "b", "concurrent"), owner.data.first().pinnedIds)
        owner.setColor("offline", "BROWSER")
        owner.resetToDefaults()
        assertEquals(MinusOneQuickToolsState(), owner.data.first())
        assertNull(store.data.first()[stringPreferencesKey("pinned_ids_v1")])
        assertNull(store.data.first()[stringPreferencesKey("colors_v1")])
    }

    @Test fun `malformed persisted data propagates and is never overwritten`() = diskTest { owner, store ->
        store.edit { it[stringPreferencesKey("pinned_ids_v1")] = "broken-json" }
        try { owner.data.first(); fail("corrupt data accepted") } catch (_: kotlinx.serialization.SerializationException) { }
        try { owner.addShortcut("new"); fail("corrupt data overwritten") } catch (_: kotlinx.serialization.SerializationException) { }
        assertEquals("broken-json", store.data.first()[stringPreferencesKey("pinned_ids_v1")])
        owner.resetToDefaults()
    }

    @Test fun `storage failures and cancellation propagate unchanged`() = runBlocking {
        for (failure in listOf(IOException("disk unavailable"), CancellationException("cancelled"))) {
            val owner = MinusOneQuickToolsPreferences(object : DataStore<Preferences> {
                override val data: Flow<Preferences> = flow { throw failure }
                override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = throw failure
            })
            try { owner.data.first(); fail("read failure swallowed") } catch (actual: Exception) { assertSame(failure, actual) }
            try { owner.addShortcut("a"); fail("write failure swallowed") } catch (actual: Exception) { assertSame(failure, actual) }
        }
    }
}
