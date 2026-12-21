package com.kiyori.feature.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import com.ai.assistance.operit.data.preferences.ToolboxGroup
import com.ai.assistance.operit.data.preferences.ToolboxLayout
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import org.junit.Assert.*
import org.junit.Test

class ToolboxCatalogTest {
    @Test fun groupProjectionRespectsCustomOrderAndIncludesEmptyGroups() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.memory_library")))
        val prefs = ToolboxDisplayPreferences(layout = ToolboxLayout(order = listOf("AI", "CONTENT")))
        val projection = orderedToolboxGroups(tools, prefs)
        assertEquals("AI", projection.keys.first().id)
        assertEquals("toolbox.memory_library", projection.values.first().single().id)
        assertEquals(prefs.layout.orderedGroups(), projection.keys.toList())
        assertEquals(searchToolboxItems(tools, prefs, ""), projection.values.flatten())
    }

    @Test fun libraryFindsHiddenToolsAndPreservesIndependentShortcutOrder() {
        val tools = buildToolboxCatalog(emptyList())
        val prefs = ToolboxDisplayPreferences(
            hiddenToolIds = setOf(DOCUMENT_TOOL_ID),
            aiDrawerShortcuts = listOf(MUSIC_TOOL_ID, "gone", DOCUMENT_TOOL_ID),
        )
        val workbench = tools.visibleOnWorkbench(prefs)
        assertFalse(workbench.any { it.id == DOCUMENT_TOOL_ID })
        assertTrue(searchToolboxItems(workbench, prefs, "文档").isEmpty())
        assertEquals(listOf(DOCUMENT_TOOL_ID),
            filterToolboxLibrary(tools, prefs, ToolboxFilter.HIDDEN, "文档").map { it.id })
        assertEquals(listOf(MUSIC_TOOL_ID, DOCUMENT_TOOL_ID),
            filterToolboxLibrary(tools, prefs, ToolboxFilter.SHORTCUTS, "").map { it.id })
    }

    @Test fun toolTopBarsUseTheSamePresentationAsTheCatalog() {
        val expected = mapOf("toolbox.sql_viewer" to "数据库工具", "toolbox.html_packager" to "应用工坊",
            "toolbox.tool_tester" to "工具测试", "toolbox.process_limit_remover" to "幻象进程限制",
            "toolbox.terminal" to "命令终端", "toolbox.ffmpeg_toolbox" to "剪辑",
            "toolbox.question_bank" to "题库")
        val tools = buildToolboxCatalog(expected.keys.map(::entry))
        expected.forEach { (id, title) -> assertEquals(title, toolboxRouteTitle(tools, "route:$id")) }
        assertNull(toolboxRouteTitle(tools, "unknown:child"))
    }
    @Test fun bundledPluginsUseExplicitOwnerAndPreserveUserGrouping() {
        val packages = mapOf(
            "linux_ssh" to ToolboxCategory.DEVICE,
            "com.kiyori.linux_ssh_bundle" to ToolboxCategory.DEVICE,
            "windows_control" to ToolboxCategory.DEVICE,
            "com.kiyori.windows_bundle" to ToolboxCategory.DEVICE,
            "remote_kiyori" to ToolboxCategory.DEVICE,
            "com.kiyori.remote_kiyori_bundle" to ToolboxCategory.DEVICE,
            "message_insert" to ToolboxCategory.AI,
            "com.kiyori.message_insert_bundle" to ToolboxCategory.AI,
            "qqbot" to ToolboxCategory.AI,
            "com.kiyori.qqbot_bundle" to ToolboxCategory.AI,
            "worldbook" to ToolboxCategory.AI,
            "com.kiyori.worldbook" to ToolboxCategory.AI,
        )
        for ((name, category) in packages) {
            val source = entry("toolpkg:$name:module").copy(ownerPackageName = name)
            val tool = buildToolboxCatalog(listOf(source)).last()
            assertEquals(name, category, tool.category)
            assertEquals("custom:daily", toolboxGroupId(tool, ToolboxDisplayPreferences(
                layout = ToolboxLayout(assignments = mapOf(source.entryId to "custom:daily")))))
        }
    }

    @Test fun `search toolpkgs do not declare dedicated toolbox presentations`() {
        listOf("openai_web_search", "deepseek_web_search").forEach { name ->
            val source = entry("toolpkg:$name:module").copy(ownerPackageName = name)
            val item = buildToolboxCatalog(listOf(source)).last()
            assertEquals(ToolboxCategory.EXTENSION, item.category)
            assertEquals("插件测试", item.title)
        }
    }

    @Test fun `initial groups separate reading media text and development with short tool names`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.text_to_speech"), entry("toolbox.speech_to_text"), entry("toolbox.html_packager")))
        assertEquals(listOf("文档", "音乐"), tools.take(2).map { it.title })
        assertTrue(tools[0].matches("文档工作台"))
        assertTrue(tools[1].matches("音乐播放器"))
        assertEquals(listOf("影音阅读", "文本处理", "图片处理", "AI 助手", "开发调试", "设备管理", "未分组"),
            ToolboxLayout().orderedGroups().map { it.title })
        assertEquals(listOf("toolbox.text_to_speech", "toolbox.speech_to_text"),
            orderedToolboxGroup(tools, "TEXT", ToolboxDisplayPreferences()).map { it.id })
        assertEquals(listOf("toolbox.html_packager"), orderedToolboxGroup(tools, "DEVELOPMENT", ToolboxDisplayPreferences()).map { it.id })
    }
    @Test fun bilibiliLibraryIsSearchableContentTool() {
        val item = buildToolboxCatalog(listOf(entry("toolbox.bilibili"))).single { it.id == "toolbox.bilibili" }
        assertEquals(ToolboxCategory.CONTENT, item.category)
        assertTrue(item.matches("字幕 下载"))
        assertTrue(item.matches("bilibilias"))
    }
    @Test fun `bangumi uses registered content entry and appears in toolbox search`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.bilibili")))
        val item = tools.single { it.id == "toolbox.bilibili" }
        assertEquals(ToolboxCategory.CONTENT, item.category)
        assertEquals("哔哩哔哩", item.title)
        assertTrue(item.matches("B站"))
        assertTrue(item.matches("番剧 搜索"))
        assertNotNull(item.entry)
    }
    @Test fun `declared plugin purposes are explicit and never override saved grouping`() {
        val declared = entry("toolpkg:test:run").copy(category = " Content ")
        val tools = buildToolboxCatalog(listOf(declared, entry("toolpkg:unknown:run").copy(category = "Research")))
        val declaredTool = tools.single { it.id == declared.entryId }
        assertEquals(ToolboxCategory.CONTENT, declaredTool.category)
        assertEquals(ToolboxCategory.EXTENSION, tools.single { it.id == "toolpkg:unknown:run" }.category)
        val prefs = ToolboxDisplayPreferences(layout = ToolboxLayout(assignments = mapOf(declared.entryId to "EXTENSION")))
        assertEquals("EXTENSION", toolboxGroupId(declaredTool, prefs))
        assertEquals("EXTENSION", toolboxGroupId(declaredTool.copy(category = ToolboxCategory.AI), prefs))
        assertEquals(ToolboxCategory.DEVELOPMENT,
            buildToolboxCatalog(listOf(entry("toolbox.terminal").copy(category = "content"))).last().category)
    }

    @Test fun `anima registered entry keeps stable identity category and search terms`() {
        val id = "toolbox.anima_local_generation"
        val registered = entry(id).copy(routeId = "native.anima_local_generation", category = "ai")
        val catalog = buildToolboxCatalog(listOf(registered, registered))
        val anima = catalog.single { it.id == id }
        assertEquals("图片生成", anima.title)
        assertEquals(ToolboxCategory.IMAGE, anima.category)
        assertEquals(registered, anima.entry)
        assertTrue(anima.matches("NPU 天玑"))
        assertEquals("图片生成", toolboxRouteTitle(catalog, registered.routeId))
    }

    private fun entry(id: String, surface: NavigationSurface = NavigationSurface.TOOLBOX) =
        NavigationEntrySpec(id, "route:$id", surface, "插件测试", "转换文件", Icons.Outlined.Build)

    @Test fun `document is first and catalog deduplicates entries without importing AI management pages`() {
        val catalog = buildToolboxCatalog(listOf(entry("toolbox.terminal"), entry("toolbox.terminal"),
            entry("main.packages", NavigationSurface.MAIN_SIDEBAR_TOOLS)))
        assertEquals(listOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID, READING_TOOL_ID, WEATHER_TOOL_ID, "toolbox.terminal"), catalog.map { it.id })
        assertTrue(catalog.single { it.id == MUSIC_TOOL_ID }.matches("音乐 播放"))
        assertTrue(catalog.single { it.id == WEATHER_TOOL_ID }.matches("天气 预报 和风 AQI"))
        assertNull(catalog.first().entry)
        assertEquals(ToolboxCategory.DEVELOPMENT, catalog.last().category)
    }

    @Test fun `dynamic action and route arguments survive projection`() {
        val source = entry("toolpkg:demo:run").copy(routeArgs = mapOf("view" to "files"),
            action = com.kiyori.app.ai.navigation.NavigationEntryActionSpec("run"))
        val tool = buildToolboxCatalog(listOf(source)).last()
        assertSame(source, tool.entry)
        assertEquals(ToolboxCategory.EXTENSION, tool.category)
    }

    @Test fun `search uses names aliases descriptions and all query words case insensitively`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.ffmpeg_toolbox"), entry("toolbox.text_to_speech")))
        assertTrue(tools.first().matches("  pdf  "))
        val ffmpeg = tools.single { it.id == "toolbox.ffmpeg_toolbox" }
        val speech = tools.single { it.id == "toolbox.text_to_speech" }
        assertTrue(ffmpeg.matches("ffmpeg 视频转换"))
        assertFalse(ffmpeg.matches("ffmpeg 朗读"))
        assertTrue(speech.matches("朗读"))
        assertTrue(speech.matches("转换文件"))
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
            orderedToolboxGroup(tools, ToolboxCategory.DEVELOPMENT.name, ToolboxDisplayPreferences(),
                listOf("unavailable", DOCUMENT_TOOL_ID, "toolbox.logcat", "toolbox.logcat")).map { it.id })
        assertEquals(listOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID, READING_TOOL_ID, WEATHER_TOOL_ID), orderedToolboxGroup(tools, ToolboxCategory.CONTENT.name, ToolboxDisplayPreferences()).map { it.id })
    }

    @Test fun `search reflects saved category order without adding duplicate favorites or changing sort scope`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.terminal"), entry("toolbox.logcat"), entry("toolbox.sql_viewer")))
        val original = listOf("toolbox.terminal", "toolbox.logcat", "toolbox.sql_viewer")
        val moved = moveToolboxItem(original, "toolbox.sql_viewer", ToolboxMove.FIRST)
        val orders = mapOf(ToolboxCategory.DEVELOPMENT.name to moved)
        assertEquals(listOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID, READING_TOOL_ID, WEATHER_TOOL_ID) + moved, searchToolboxItems(tools, ToolboxDisplayPreferences(categoryOrders = orders), "").map { it.id })
        assertEquals(listOf("toolbox.sql_viewer"), searchToolboxItems(tools, ToolboxDisplayPreferences(categoryOrders = orders), "数据库").map { it.id })
        assertEquals(moved, orders[ToolboxCategory.DEVELOPMENT.name])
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

    @Test fun `user grouping overrides defaults and search follows group order without losing tools`() {
        val tools = buildToolboxCatalog(listOf(entry("toolbox.terminal"), entry("toolpkg:test:run")))
        val group = ToolboxGroup("custom:daily", "日常")
        val preferences = ToolboxDisplayPreferences(
            layout = ToolboxLayout(groups = listOf(group), order = listOf(group.id),
                assignments = mapOf("toolbox.terminal" to group.id, "toolpkg:test:run" to "CONTENT")),
        )
        assertEquals(listOf("toolbox.terminal"), orderedToolboxGroup(tools, group.id, preferences).map { it.id })
        assertTrue(orderedToolboxGroup(tools, "DEVELOPMENT", preferences).isEmpty())
        assertEquals(listOf("toolbox.terminal", DOCUMENT_TOOL_ID, MUSIC_TOOL_ID, READING_TOOL_ID, WEATHER_TOOL_ID, "toolpkg:test:run"), searchToolboxItems(tools, preferences, "").map { it.id })
        assertEquals(group.id, toolboxGroupId(tools.single { it.id == "toolbox.terminal" }.copy(title = "重命名"), preferences))
        assertEquals(listOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID, READING_TOOL_ID, WEATHER_TOOL_ID, "toolpkg:test:run"), searchToolboxItems(tools.filter { it.id != "toolbox.terminal" }, preferences, "").map { it.id })
    }

    @Test fun `reading is a distinct searchable content tool and preserves default favorites`() {
        val catalog = buildToolboxCatalog(emptyList())
        val reading = catalog.single { it.id == READING_TOOL_ID }
        assertEquals("阅读", reading.title)
        assertEquals(ToolboxCategory.CONTENT, reading.category)
        assertTrue(reading.matches("txt epub"))
        assertTrue(reading.matches("书源 漫画"))
        assertNull(reading.entry)
        val favorites = com.kiyori.data.preferences.ToolboxDisplayPreferences().favorites
        assertFalse(favorites.contains(READING_TOOL_ID))
        assertEquals(listOf(reading), orderedToolboxFavorites(catalog, listOf(READING_TOOL_ID)))
    }
}
