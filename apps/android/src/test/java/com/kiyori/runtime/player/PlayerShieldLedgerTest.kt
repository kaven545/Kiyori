package com.kiyori.runtime.player

import android.app.Application
import android.content.Context
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.ai.assistance.operit.core.player.toJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class PlayerShieldLedgerTest {
    private val active = PlayerShieldEntry(7, deleted = false)
    private val deleted = active.copy(deleted = true)

    private fun tombstones(range: IntRange) = range.associate { "word$it" to deleted }

    // 构造旧写端可以生成、当前写端必须拒绝的原文。
    private fun raw(entries: Map<String, PlayerShieldEntry>): String = JSONObject().apply {
        entries.forEach { (key, entry) ->
            put(key, JSONObject().put("updated", entry.updated).put("deleted", entry.deleted))
        }
    }.toString()

    private fun assertRejected(entries: Map<String, PlayerShieldEntry>) {
        assertThrows(IllegalArgumentException::class.java) { decodePlayerShieldEntries(raw(entries)) }
        assertThrows(IllegalArgumentException::class.java) { encodePlayerShieldEntries(entries) }
        assertThrows(IllegalArgumentException::class.java) { projectPlayerShieldWords(entries) }
        assertThrows(IllegalArgumentException::class.java) { mergePlayerShieldEntries(emptyMap(), entries) }
    }

    @Test fun tombstonesCountEvenWhenTheDisplayIsEmpty() {
        val full = tombstones(1..4000)
        assertEquals("", projectPlayerShieldWords(full))
        assertEquals(full, decodePlayerShieldEntries(encodePlayerShieldEntries(full)))
        assertRejected(full + ("extra" to deleted))
        assertRejected(full + ("extra" to active))
    }

    @Test fun wordBoundariesIncludeSeparatorsAndValidateDeletedKeys() {
        val full = mapOf("a".repeat(3998) to active, "b" to active, "c".repeat(4000) to deleted)
        assertEquals(4000, projectPlayerShieldWords(full).length)
        assertEquals(full, decodePlayerShieldEntries(encodePlayerShieldEntries(full)))
        assertRejected(mapOf("a".repeat(3999) to active, "b" to active))
        assertRejected(mapOf("a".repeat(4001) to deleted))
        assertRejected(mapOf("a\nb" to deleted))
        assertRejected(mapOf(" " to active))
    }

    @Test fun equalTimeDeletionWinsInBothDirectionsAndStaysDeleted() {
        val old = mapOf("old" to active)
        val removal = mapOf("old" to deleted)
        assertEquals(removal, mergePlayerShieldEntries(old, removal))
        assertEquals(removal, mergePlayerShieldEntries(removal, old))
        val restored = decodePlayerShieldEntries(encodePlayerShieldEntries(removal))
        assertEquals("", projectPlayerShieldWords(mergePlayerShieldEntries(restored, old)))
    }

    @Test fun keysCannotSplitOrChangeIdentityWhenSettingsAreReadBack() {
        val history = tombstones(1..3999)
        val store = openStore()
        store.mergeDanmakuShieldEntries(history)
        val before = preferences.all
        for (key in listOf(" x ", "a\rb")) {
            assertRejected(history + (key to active))
            assertRejected(mapOf(key to deleted))
            assertThrows(IllegalArgumentException::class.java) {
                store.mergeDanmakuShieldEntries(mapOf(key to active))
            }
            assertEquals(before, preferences.all)
            assertEquals(history, openStore().danmakuShieldEntries())
        }
        val accepted = mapOf("a b" to active)
        store.mergeDanmakuShieldEntries(accepted)
        assertEquals(history + accepted, openStore().danmakuShieldEntries())
    }

    @Test fun disjointSnapshotsMustFitBeforeTheUploadSinkReceivesAnything() {
        val local = tombstones(1..2000)
        val uploads = mutableListOf<String>()
        fun prepare(remote: Map<String, PlayerShieldEntry>) {
            val merged = mergePlayerShieldEntries(local, decodePlayerShieldEntries(raw(remote)))
            projectPlayerShieldWords(merged)
            uploads.add(encodePlayerShieldEntries(merged))
        }
        assertThrows(IllegalArgumentException::class.java) { prepare(tombstones(2001..4001)) }
        assertTrue(uploads.isEmpty())
        prepare(tombstones(2001..4000))
        assertEquals(tombstones(1..4000), decodePlayerShieldEntries(uploads.single()))
    }

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val preferences get() = context.getSharedPreferences("kiyori_player_settings", Context.MODE_PRIVATE)

    // 每次重新构造读取同一组隔离偏好，不复用进程单例中的内存值。
    private fun openStore(): PlayerSettingsStore =
        PlayerSettingsStore::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(context)

    @Test fun legacyWordsStartAtZeroAndRemovalStillRoundTripsAtTheKeyLimit() {
        val settings = PlayerDanmakuSettings(blockedWords = "legacy")
        preferences.edit().putString("danmaku_settings", settings.toJson()).apply()
        val store = openStore()
        assertEquals(mapOf("legacy" to PlayerShieldEntry(0, false)), store.danmakuShieldEntries())
        assertFalse(preferences.contains("danmaku_shield_sync"))
        store.mergeDanmakuShieldEntries(tombstones(1..3999))
        store.setDanmaku(settings.copy(blockedWords = ""))
        val restored = openStore()
        assertEquals("", restored.current.danmaku.blockedWords)
        assertEquals(4000, restored.danmakuShieldEntries().size)
        assertTrue(restored.danmakuShieldEntries().getValue("legacy").deleted)
    }

    @Test fun mergedOverflowLeavesBothPreferencesAndPublishedStateIntact() {
        val store = openStore()
        store.mergeDanmakuShieldEntries(tombstones(1..2000))
        val before = preferences.all
        val state = store.current
        assertThrows(IllegalArgumentException::class.java) {
            store.mergeDanmakuShieldEntries(tombstones(2001..4001))
        }
        assertEquals(before, preferences.all)
        assertEquals(state, store.current)
        assertEquals(tombstones(1..2000), openStore().danmakuShieldEntries())
    }

    @Test fun addingANewKeyToFullHistoryFailsBeforeEitherPreferenceChanges() {
        val store = openStore()
        store.mergeDanmakuShieldEntries(tombstones(1..4000))
        val before = preferences.all
        val state = store.current
        assertThrows(IllegalArgumentException::class.java) {
            store.setDanmaku(state.danmaku.copy(blockedWords = "new"))
        }
        assertEquals(before, preferences.all)
        assertEquals(state, store.current)
        assertEquals(tombstones(1..4000), openStore().danmakuShieldEntries())
    }

    @Test fun unreadableHistoryAndLegacyUnionOverflowStayReadOnlyAcrossEditsAndStyleChanges() {
        val settings = PlayerDanmakuSettings(blockedWords = "legacy")
        for (ledger in listOf(raw(tombstones(1..4001)), raw(tombstones(1..4000)), "{")) {
            preferences.edit().putString("danmaku_settings", settings.toJson())
                .putString("danmaku_shield_sync", ledger).apply()
            val store = openStore()
            val before = preferences.all
            assertThrows(IllegalArgumentException::class.java) { store.danmakuShieldEntries() }
            assertThrows(IllegalArgumentException::class.java) {
                store.setDanmaku(settings.copy(blockedWords = ""))
            }
            assertThrows(IllegalArgumentException::class.java) {
                store.mergeDanmakuShieldEntries(mapOf("other" to active))
            }
            assertEquals(before, preferences.all)
            assertEquals(settings, store.current.danmaku)
            val style = settings.copy(opacity = 30)
            store.setDanmaku(style)
            assertEquals(style, openStore().current.danmaku)
            assertEquals(ledger, preferences.getString("danmaku_shield_sync", null))
            assertThrows(IllegalArgumentException::class.java) { openStore().danmakuShieldEntries() }
        }
    }
}
