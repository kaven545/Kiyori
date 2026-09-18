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

    private fun syntheticTools(count: Int): List<ToolboxItem> = (0 until count).map {
        ToolboxItem("tool:$it", "工具$it", "", Icons.Outlined.Build, ToolboxCategory.entries[it % ToolboxCategory.entries.size])
    }

    @Test fun `search reflects saved category order without adding duplicate favorites or changing sort scope`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.terminal"), entry("toolbox.logcat"), entry("toolbox.sql_viewer")))
        val original = listOf("toolbox.terminal", "toolbox.logcat", "toolbox.sql_viewer")
        val moved = moveToolboxItem(original, "toolbox.sql_viewer", ToolboxMove.FIRST)
        val orders = mapOf(ToolboxCategory.DEVELOPMENT.name to moved)
        assertEquals(listOf(DOCUMENT_TOOL_ID) + moved, searchToolboxItems(tools, orders, "").map { it.id })
        assertEquals(listOf("toolbox.sql_viewer"), searchToolboxItems(tools, orders, "数据库").map { it.id })
        assertEquals(moved, orders[ToolboxCategory.DEVELOPMENT.name])
    }

    @Test fun `every small category and overlapping favorites have distinct random colors`() {
        val tools = syntheticTools(40)
        for (seed in 0 until 100) for (count in listOf(0, 1, 5, 12, 13, 35)) {
            val favorites = tools.take(count).map { it.id }
            val colors = buildToolboxPaletteAssignments(tools, favorites + "disabled", seed, 12)
            assertEquals(tools.map { it.id }.toSet(), colors.keys)
            ToolboxCategory.entries.forEach { category ->
                val ids = tools.filter { it.category == category }.map { it.id }
                assertEquals(ids.size, ids.map { colors.getValue(it) }.toSet().size)
            }
            if (count <= 12) assertEquals(count, favorites.map { colors.getValue(it) }.toSet().size)
            assertTrue(colors.values.all { it in 0..11 })
        }
    }

    @Test fun `palette assignments ignore sorting but change with session seed`() {
        val tools = syntheticTools(40)
        val favorites = tools.take(12).map { it.id }
        val first = buildToolboxPaletteAssignments(tools, favorites, 1234, 12)
        assertEquals(first, buildToolboxPaletteAssignments(tools.reversed(), favorites.reversed(), 1234, 12))
        assertNotEquals(first, buildToolboxPaletteAssignments(tools, favorites, 5678, 12))
    }

    @Test fun `whole catalog uses unique colors when it fits and oversize categories balance reuse`() {
        val small = syntheticTools(12)
        assertEquals(12, buildToolboxPaletteAssignments(small, small.take(6).map { it.id }, 1234, 12).values.toSet().size)
        val large = syntheticTools(30).map { it.copy(category = ToolboxCategory.EXTENSION) }
        val colors = buildToolboxPaletteAssignments(large, large.take(12).map { it.id }, 1234, 12)
        val counts = colors.values.groupingBy { it }.eachCount().values
        assertEquals(12, counts.size)
        assertTrue(counts.max() - counts.min() <= 1)
    }

    @Test fun `palette constraints hold after favorites and dynamic catalog membership changes`() {
        val tools = syntheticTools(40)
        val favorites = tools.take(13).map { it.id }
        val changed = tools.drop(1) + syntheticTools(41).last()
        val colors = buildToolboxPaletteAssignments(changed, favorites, 100, 12)
        assertEquals(12, favorites.drop(1).map { colors.getValue(it) }.toSet().size)
        assertFalse(tools.first().id in colors)
        assertTrue(buildToolboxPaletteAssignments(emptyList(), favorites, 100, 12).isEmpty())
    }

    @Test fun `quick actions move within visible order and preserve disabled slots`() {
        val stored = listOf("a", "hidden", "b", "c", "d")
        val visible = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b", "d"), moveToolboxItem(visible, "c", ToolboxMove.FIRST))
        assertEquals(listOf("a", "c", "d", "b"), moveToolboxItem(visible, "b", ToolboxMove.LAST))
        assertEquals(listOf("a", "c", "b", "d"), moveToolboxItem(visible, "c", ToolboxMove.PREVIOUS))
        assertEquals(listOf("a", "c", "b", "d"), moveToolboxItem(visible, "b", ToolboxMove.NEXT))
        assertEquals(listOf("d", "hidden", "a", "b", "c"),
            mergeToolboxVisibleOrder(stored, moveToolboxItem(visible, "d", ToolboxMove.FIRST)))
        assertEquals(visible, moveToolboxItem(visible, "a", ToolboxMove.PREVIOUS))
        assertEquals(visible, moveToolboxItem(visible, "d", ToolboxMove.NEXT))
        assertEquals(visible, moveToolboxItem(visible, "missing", ToolboxMove.FIRST))
        ToolboxMove.entries.forEach {
            assertEquals(listOf("a"), moveToolboxItem(listOf("a"), "a", it))
            assertTrue(moveToolboxItem(emptyList(), "a", it).isEmpty())
        }
    }
}
