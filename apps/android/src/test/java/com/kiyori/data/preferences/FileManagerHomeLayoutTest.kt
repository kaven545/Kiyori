package com.kiyori.data.preferences

import com.ai.assistance.operit.data.preferences.FileManagerHomeLayout
import com.ai.assistance.operit.data.preferences.FileManagerHomeShortcut
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.clearHomeGroupColors
import com.ai.assistance.operit.data.preferences.homeItemColor
import com.ai.assistance.operit.data.preferences.homeLayout
import com.ai.assistance.operit.data.preferences.resetBrowsing
import com.ai.assistance.operit.data.preferences.withHomeItemColor
import com.ai.assistance.operit.data.preferences.withHomeLayout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class FileManagerHomeLayoutTest {
    @Test fun `drag moves by stable identity in both directions and ignores header targets`() {
        val ids = listOf("a", "b", "c", "d")
        val layout = FileManagerHomeLayout(hidden = setOf("b"))
        val moved = layout.moveTo(ids, "a", "d")
        assertEquals(listOf("b", "c", "d", "a"), moved.order)
        assertEquals(ids, moved.moveTo(ids, "a", "b").order)
        assertEquals(layout.hidden, moved.hidden)
        assertEquals(moved, moved.moveTo(ids, "a", "hint"))
        assertEquals(moved, moved.moveTo(ids, "missing", "a"))
    }

    @Test fun `drop reconciles removed and added entries without overwriting visibility`() {
        val current = FileManagerHomeLayout(listOf("a", "b", "c", "new"), setOf("c"))
        val dropped = current.withOrder(listOf("a", "c", "new"), listOf("c", "b", "a", "c"))
        assertEquals(listOf("c", "a", "new"), dropped.order)
        assertEquals(setOf("c"), dropped.hidden)
        assertEquals(dropped, Json.decodeFromString<FileManagerHomeLayout>(Json.encodeToString(dropped)))
    }

    @Test fun `search filters roundtrip with frozen time boundaries`() {
        val draft = com.kiyori.feature.files.models.FileManagerFilterDraft(days = 7, formats = "PDF,txt", minimum = "1")
        val filter = draft.compile(now = 1789800000000L)
        assertEquals(draft, Json.decodeFromString<com.kiyori.feature.files.models.FileManagerFilterDraft>(Json.encodeToString(draft)))
        val restored = Json.decodeFromString<com.kiyori.feature.files.models.FileManagerFilter>(Json.encodeToString(filter))
        assertEquals(filter, restored)
        assertEquals(1789800000000L, restored.before)
    }
    @Test fun `layout reconciles obsolete duplicate and newly added entries before limiting visible items`() {
        val ids = (1..12).map { "item$it" }
        val layout = FileManagerHomeLayout(listOf("deleted", "item3", "item3", "item2"), setOf("item2", "item4"))
        assertEquals(listOf("item3", "item1", "item5", "item6", "item7", "item8", "item9", "item10"), layout.visible(ids, 8))
        assertEquals(12, layout.ordered(ids).size)
    }

    @Test fun `move preserves hidden identities and moves only in the selected group`() {
        val ids = listOf("a", "b", "c")
        val settings = FileManagerSettings(homeLayouts = mapOf("quick" to FileManagerHomeLayout(hidden = setOf("b"))))
        val moved = settings.withHomeLayout("types") { it.move(ids, "c", -1) }
        assertEquals(listOf("a", "c", "b"), moved.homeLayout("types").ordered(ids))
        assertEquals(settings.homeLayout("quick"), moved.homeLayout("quick"))
        assertEquals(moved.homeLayout("types"), moved.homeLayout("types").move(ids, "unknown", -1))
        assertEquals(listOf("a", "b", "c"), FileManagerHomeLayout().move(ids, "a", -1).ordered(ids))
    }

    @Test fun `new preferences roundtrip while old payload keeps default layout and reset preserves shortcuts`() {
        val old = Json.decodeFromString<FileManagerSettings>("{\"showHiddenFiles\":false}")
        assertTrue(old.homeLayouts.isEmpty()); assertTrue(old.homeShortcuts.isEmpty())
        val configured = old.copy(homeLayouts = mapOf("storage" to FileManagerHomeLayout(listOf("LINUX"), setOf("INTERNAL"))),
            homeShortcuts = listOf(FileManagerHomeShortcut("app:sample", "示例", "org.example", true,
                listOf("/storage/emulated/0/Android/media/org.example", "/storage/emulated/0/Download/example"))))
        assertEquals(configured, Json.decodeFromString<FileManagerSettings>(Json.encodeToString(configured)))
        assertEquals(configured.homeShortcuts, configured.resetBrowsing().homeShortcuts)
        assertEquals(configured.homeLayouts, configured.resetBrowsing().homeLayouts)
        val legacy = Json.decodeFromString<FileManagerHomeShortcut>("""{"id":"app:old","title":"旧入口","target":"org.example","application":true}""")
        assertTrue(legacy.directories.isEmpty())
    }

    @Test fun `visible reorder skips hidden items and home item colors roundtrip cleanly`() {
        val ids = listOf("IMAGE", "VIDEO", "AUDIO", "DOCUMENT")
        val layout = FileManagerHomeLayout(hidden = setOf("VIDEO"))
        val movedPrev = layout.moveVisible(ids, "AUDIO", -1)
        assertEquals(listOf("AUDIO", "IMAGE", "DOCUMENT"), movedPrev.visible(ids))
        assertEquals(setOf("VIDEO"), movedPrev.hidden)
        val movedEnd = movedPrev.moveVisibleToEdge(ids, "AUDIO", first = false)
        assertEquals(listOf("IMAGE", "DOCUMENT", "AUDIO"), movedEnd.visible(ids))
        val movedFirst = movedEnd.moveVisibleToEdge(ids, "AUDIO", first = true)
        assertEquals(listOf("AUDIO", "IMAGE", "DOCUMENT"), movedFirst.visible(ids))

        val colored = FileManagerSettings()
            .withHomeItemColor("types", "IMAGE", "BROWSER")
            .withHomeItemColor("quick", "downloads", "DOWNLOADS")
        assertEquals("BROWSER", colored.homeItemColor("types", "IMAGE"))
        assertEquals("DOWNLOADS", colored.homeItemColor("quick", "downloads"))
        val restored = Json.decodeFromString<FileManagerSettings>(Json.encodeToString(colored))
        assertEquals(colored.homeColors, restored.homeColors)
        assertEquals(colored.homeColors, colored.resetBrowsing().homeColors)
        val cleared = colored.clearHomeGroupColors("types")
        assertNull(cleared.homeItemColor("types", "IMAGE"))
        assertEquals("DOWNLOADS", cleared.homeItemColor("quick", "downloads"))
    }
}
