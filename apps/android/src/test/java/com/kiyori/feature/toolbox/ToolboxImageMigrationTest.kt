package com.kiyori.feature.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import com.ai.assistance.operit.data.preferences.ToolboxGroup
import com.ai.assistance.operit.data.preferences.ToolboxLayout
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.data.preferences.IMAGE_EDITOR_TOOL_ID
import com.kiyori.data.preferences.LEGACY_IMAGE_COMPRESS_TOOL_ID
import com.kiyori.data.preferences.LEGACY_IMAGE_STITCH_TOOL_ID
import com.kiyori.data.preferences.LEGACY_IMAGE_UPSCALE_TOOL_ID
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.mergeImageEditorToolPreferences
import com.kiyori.data.preferences.mergeToolboxEntryPreferences
import com.kiyori.data.preferences.migrateToolboxImageGroup
import org.junit.Assert.*
import org.junit.Test

class ToolboxImageMigrationTest {
    private val genId = "toolbox.anima_local_generation"

    @Test fun freshOrUnrelatedPreferencesRequireNoWrite() {
        val original = ToolboxDisplayPreferences(categoryOrders = mapOf("AI" to listOf("other")))
        assertSame(original, migrateToolboxImageGroup(original))
        assertSame(original, mergeImageEditorToolPreferences(original))
        val fresh = ToolboxDisplayPreferences()
        assertSame(fresh, migrateToolboxImageGroup(fresh))
        assertSame(fresh, mergeImageEditorToolPreferences(fresh))
    }

    @Test fun oldFullSystemOrderInsertsImagesAfterTextAndRetainsCustomGroups() {
        val layout = ToolboxLayout(groups = listOf(ToolboxGroup("custom:daily", "日常")), order = listOf("CONTENT", "TEXT", "AI", "DEVELOPMENT", "DEVICE", "EXTENSION", "custom:daily"))
        assertEquals(listOf("CONTENT", "TEXT", "IMAGE", "AI", "DEVELOPMENT", "DEVICE", "EXTENSION", "custom:daily"), layout.orderedGroups().map { it.id })
        val partial = layout.copy(order = listOf("custom:daily"))
        assertEquals(listOf("custom:daily", "CONTENT", "TEXT", "IMAGE", "AI", "DEVELOPMENT", "DEVICE", "EXTENSION"), partial.orderedGroups().map { it.id })
    }

    @Test fun migrationKeepsStableReferencesAndCustomAssignments() {
        val value = ToolboxDisplayPreferences(favorites = listOf(genId), colors = mapOf(genId to "GREEN"), aiDrawerShortcuts = listOf(genId),
            layout = ToolboxLayout(assignments = mapOf(genId to "AI")), categoryOrders = mapOf("AI" to listOf("other", genId)))
        val migrated = migrateToolboxImageGroup(value)
        assertEquals("IMAGE", migrated.layout.assignments[genId]); assertEquals(listOf("other"), migrated.categoryOrders["AI"])
        assertEquals(value.favorites, migrated.favorites); assertEquals(value.colors, migrated.colors); assertEquals(value.aiDrawerShortcuts, migrated.aiDrawerShortcuts)
        assertEquals(migrated, migrateToolboxImageGroup(migrated))
        val custom = value.copy(layout = ToolboxLayout(assignments = mapOf(genId to "custom:mine")))
        assertEquals(custom, migrateToolboxImageGroup(custom))
    }

    @Test fun mergeLegacyThreeImageToolsRespectsDeterministicPriorityAndCleansCrossGroupGhosts() {
        val prefs = ToolboxDisplayPreferences(
            favorites = listOf(LEGACY_IMAGE_UPSCALE_TOOL_ID, "other", LEGACY_IMAGE_STITCH_TOOL_ID, LEGACY_IMAGE_COMPRESS_TOOL_ID),
            aiDrawerShortcuts = listOf(LEGACY_IMAGE_COMPRESS_TOOL_ID, "toolbox.memory_library", LEGACY_IMAGE_UPSCALE_TOOL_ID),
            colors = mapOf(
                LEGACY_IMAGE_UPSCALE_TOOL_ID to "PURPLE",
                LEGACY_IMAGE_COMPRESS_TOOL_ID to "GREEN",
                LEGACY_IMAGE_STITCH_TOOL_ID to "BLUE",
            ),
            layout = ToolboxLayout(
                groups = listOf(ToolboxGroup("custom:a", "常用修图"), ToolboxGroup("custom:b", "其他")),
                assignments = mapOf(
                    LEGACY_IMAGE_COMPRESS_TOOL_ID to "custom:b",
                    LEGACY_IMAGE_STITCH_TOOL_ID to "custom:a",
                    LEGACY_IMAGE_UPSCALE_TOOL_ID to "IMAGE",
                ),
            ),
            categoryOrders = mapOf(
                "IMAGE" to listOf(genId, LEGACY_IMAGE_UPSCALE_TOOL_ID),
                "custom:a" to listOf("keep-before", LEGACY_IMAGE_STITCH_TOOL_ID, "keep-after"),
                "custom:b" to listOf(LEGACY_IMAGE_COMPRESS_TOOL_ID, "stay"),
            ),
        )
        val merged = mergeToolboxEntryPreferences(prefs)
        assertEquals(listOf(IMAGE_EDITOR_TOOL_ID, "other"), merged.favorites)
        assertEquals(listOf(IMAGE_EDITOR_TOOL_ID, "toolbox.memory_library"), merged.aiDrawerShortcuts)
        // stitch -> compress -> upscale 确定性优先级
        assertEquals("BLUE", merged.colors[IMAGE_EDITOR_TOOL_ID])
        assertEquals("custom:a", merged.layout.assignments[IMAGE_EDITOR_TOOL_ID])
        assertFalse(merged.colors.keys.any { it in setOf(LEGACY_IMAGE_STITCH_TOOL_ID, LEGACY_IMAGE_COMPRESS_TOOL_ID, LEGACY_IMAGE_UPSCALE_TOOL_ID) })
        // 最终归属组保留合理位置，其余组的跨组幽灵占位全部清除
        assertEquals(listOf("keep-before", IMAGE_EDITOR_TOOL_ID, "keep-after"), merged.categoryOrders["custom:a"])
        assertEquals(listOf(genId), merged.categoryOrders["IMAGE"])
        assertEquals(listOf("stay"), merged.categoryOrders["custom:b"])
        // 幂等性
        assertEquals(merged, mergeToolboxEntryPreferences(merged))
    }

    @Test fun explicitNewEditorPreferencesAlwaysWinAndEmptyListsStayEmpty() {
        val prefs = ToolboxDisplayPreferences(
            favorites = emptyList(),
            aiDrawerShortcuts = emptyList(),
            colors = mapOf(IMAGE_EDITOR_TOOL_ID to "RED", LEGACY_IMAGE_STITCH_TOOL_ID to "BLUE"),
            layout = ToolboxLayout(assignments = mapOf(IMAGE_EDITOR_TOOL_ID to "CONTENT", LEGACY_IMAGE_STITCH_TOOL_ID to "IMAGE")),
            categoryOrders = mapOf("CONTENT" to listOf(IMAGE_EDITOR_TOOL_ID), "IMAGE" to listOf(LEGACY_IMAGE_STITCH_TOOL_ID)),
        )
        val merged = mergeImageEditorToolPreferences(prefs)
        assertTrue(merged.favorites.isEmpty())
        assertTrue(merged.aiDrawerShortcuts.isEmpty())
        assertEquals("RED", merged.colors[IMAGE_EDITOR_TOOL_ID])
        assertEquals("CONTENT", merged.layout.assignments[IMAGE_EDITOR_TOOL_ID])
        assertEquals(emptyList<String>(), merged.categoryOrders["IMAGE"])
    }

    @Test fun defaultImageCategoryShowsOnlyGenerationAndEditorWithRichSearchKeywords() {
        val entries = listOf(
            NavigationEntrySpec("toolbox.anima_local_generation", "native.anima_local_generation", NavigationSurface.TOOLBOX, "图片生成", "", Icons.Outlined.Build),
            NavigationEntrySpec("toolbox.image_editor", "native.image_editor", NavigationSurface.TOOLBOX, "图片编辑", "", Icons.Outlined.Build),
        )
        val catalog = buildToolboxCatalog(entries)
        val imageTools = orderedToolboxGroup(catalog, "IMAGE", ToolboxDisplayPreferences())
        assertEquals(listOf("toolbox.anima_local_generation", "toolbox.image_editor"), imageTools.map { it.id })
        val editor = imageTools.last()
        assertEquals("图片编辑", editor.title)
        listOf("拼接", "压缩", "缩小", "放大", "超分", "格式转换", "裁剪", "滤镜", "马赛克", "水印", "相册编辑").forEach { kw ->
            assertTrue("Keyword '$kw' must match image editor", editor.matches(kw))
        }
    }
}
