package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import com.ai.assistance.operit.ui.main.navigation.NavigationEntrySpec
import com.ai.assistance.operit.ui.main.navigation.NavigationSurface
import org.junit.Assert.*
import org.junit.Test

class ToolboxCatalogTest {
    private fun entry(id: String, surface: NavigationSurface = NavigationSurface.TOOLBOX) =
        NavigationEntrySpec(id, "route:$id", surface, "插件测试", "转换文件", Icons.Outlined.Build)

    @Test fun `document is first and catalog deduplicates entries without importing AI management pages`() {
        val catalog = buildToolboxCatalog(listOf(entry("toolbox.terminal"), entry("toolbox.terminal"),
            entry("main.packages", NavigationSurface.MAIN_SIDEBAR_TOOLS)))
        assertEquals(listOf(DOCUMENT_TOOL_ID, "toolbox.terminal"), catalog.map { it.id })
        assertNull(catalog.first().entry)
        assertEquals(ToolboxCategory.DEVELOPMENT, catalog.last().category)
    }

    @Test fun `dynamic action and route arguments survive projection`() {
        val source = entry("toolpkg:demo:run").copy(routeArgs = mapOf("view" to "files"),
            action = com.ai.assistance.operit.ui.main.navigation.NavigationEntryActionSpec("run"))
        val tool = buildToolboxCatalog(listOf(source)).last()
        assertSame(source, tool.entry)
        assertEquals(ToolboxCategory.EXTENSION, tool.category)
    }

    @Test fun `search uses names aliases descriptions and all query words case insensitively`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.ffmpeg_toolbox"), entry("toolbox.text_to_speech")))
        assertTrue(tools.first().matches("  pdf  "))
        assertTrue(tools[1].matches("ffmpeg 视频转换"))
        assertFalse(tools[1].matches("ffmpeg 朗读"))
        assertTrue(tools[2].matches("朗读"))
        assertTrue(tools[2].matches("转换文件"))
    }

    @Test fun `favorites keep user order and hide unavailable tools without erasing stored identities`() {
        val ids = listOf("toolbox.terminal", "toolpkg:disabled:run", DOCUMENT_TOOL_ID, DOCUMENT_TOOL_ID)
        val tools = buildToolboxCatalog(listOf(entry("toolbox.terminal")))
        assertEquals(listOf("toolbox.terminal", DOCUMENT_TOOL_ID), orderedToolboxFavorites(tools, ids).map { it.id })
        assertEquals(listOf(DOCUMENT_TOOL_ID, "toolpkg:disabled:run", "toolbox.terminal"),
            mergeToolboxVisibleOrder(ids, listOf(DOCUMENT_TOOL_ID, "toolbox.terminal")))
        assertEquals(ids.distinct(), moveToolboxItem(ids, "missing", DOCUMENT_TOOL_ID))
        assertTrue(orderedToolboxFavorites(tools, emptyList()).isEmpty())
    }

    @Test fun `drag inserts at target rather than swapping distant tools`() {
        assertEquals(listOf("b", "c", "d", "a"), moveToolboxItem(listOf("a", "b", "c", "d"), "a", "d"))
        assertEquals(listOf("d", "a", "b", "c"), moveToolboxItem(listOf("a", "b", "c", "d"), "d", "a"))
        assertEquals(listOf("a", "b"), moveToolboxItem(listOf("a", "b"), "a", "add:b"))
    }

    @Test fun `visible order preserves disabled positions and appends new tools once`() {
        assertEquals(listOf("hidden", "c", "hidden2", "b", "a", "new"),
            mergeToolboxVisibleOrder(listOf("hidden", "a", "hidden2", "b", "c", "a"), listOf("c", "b", "a", "new", "new")))
        assertEquals(listOf("hidden"), mergeToolboxVisibleOrder(listOf("hidden"), emptyList()))
        assertEquals(listOf("b", "a"), mergeToolboxVisibleOrder(emptyList(), listOf("b", "a")))
    }

    @Test fun `category order ignores foreign and unavailable ids and appends newly registered tools`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.terminal"), entry("toolbox.logcat"), entry("toolbox.sql_viewer")))
        assertEquals(listOf("toolbox.logcat", "toolbox.terminal", "toolbox.sql_viewer"),
            orderedToolboxCategory(tools, ToolboxCategory.DEVELOPMENT,
                listOf("unavailable", DOCUMENT_TOOL_ID, "toolbox.logcat", "toolbox.logcat")).map { it.id })
        assertEquals(listOf(DOCUMENT_TOOL_ID), orderedToolboxCategory(tools, ToolboxCategory.CONTENT, emptyList()).map { it.id })
    }

    @Test fun `palette selection is stable for a session and uses every pastel across tools`() {
        val ids = (0..255).map { "tool:$it" }
        val first = ids.map { toolboxPaletteIndex(it, 1234, 12) }
        assertEquals(first, ids.map { toolboxPaletteIndex(it, 1234, 12) })
        assertNotEquals(first, ids.map { toolboxPaletteIndex(it, 5678, 12) })
        assertEquals((0..11).toSet(), first.toSet())
    }
}
